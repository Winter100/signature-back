package com.project.sign.sign.service;

import com.project.sign.member.repository.MemberRepository;
import com.project.sign.sign.entities.PersonalSignature;
import com.project.sign.sign.repository.PersonalSignatureRepository;
import com.project.sign.storage.service.SignatureImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PersonalSignatureService {
    private static final int MAX_POINTS = 20_000;
    private static final int MAX_TIME = 600_000;

    public record Summary(Long id, String title, String description, Instant createdAt,
                          boolean representative, boolean hasRecording) {}
    public record Detail(Long id, String title, String description, JsonNode recording) {}

    private final PersonalSignatureRepository signatures;
    private final MemberRepository members;
    private final SignatureImageStorage images;
    private final TransactionTemplate transactions;
    private final JsonMapper json;

    public List<Summary> list(Long ownerId) {
        return signatures.findSummaries(ownerId).stream()
                .map(row -> new Summary(row.getId(), row.getTitle(), row.getDescription(), row.getCreatedAt(),
                        Boolean.TRUE.equals(row.getRepresentative()), row.getHasRecording()))
                .toList();
    }

    public Detail detail(Long ownerId, Long id) {
        PersonalSignature sign = signatures.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(PersonalSignatureService::notFound);
        return new Detail(id, sign.getTitle(), sign.getDescription(), sign.getRecording() == null ? null : json.readTree(sign.getRecording()));
    }

    public Long create(Long ownerId, UUID key, boolean representative, JsonNode recording,
                       String title, String description) {
        String path = validateRecording(recording);
        String cleanDescription = description == null || description.isBlank() ? null : description.strip();
        images.prepare(ownerId, key);
        return transactions.execute(status -> {
            lockOwner(ownerId);
            images.attach(ownerId, key);
            PersonalSignature signature = signatures.save(new PersonalSignature(ownerId, key, path, title.strip(), cleanDescription));
            if (representative) replaceRepresentative(ownerId, signature.getId());
            return signature.getId();
        });
    }

    @Transactional
    public void setRepresentative(Long ownerId, Long id) {
        lockOwner(ownerId);
        replaceRepresentative(ownerId, id);
    }

    private void lockOwner(Long ownerId) {
        members.findActiveByIdForUpdate(ownerId).orElseThrow(PersonalSignatureService::notFound);
    }

    private void replaceRepresentative(Long ownerId, Long id) {
        signatures.clearRepresentative(ownerId);
        if (signatures.setRepresentative(id, ownerId) != 1) throw notFound();
    }

    private String validateRecording(JsonNode recording) {
        if (recording == null || recording.isNull()) throw invalidRecording();
        JsonNode strokes = recording.path("strokes");
        JsonNode version = recording.path("version");
        if (!version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1
                || !strokes.isArray() || strokes.isEmpty()) throw invalidRecording();

        int count = 0;
        double previousTime = 0;
        var cleanStrokes = json.createArrayNode();
        for (JsonNode stroke : strokes) {
            JsonNode pen = stroke.path("pen");
            JsonNode color = pen.path("color");
            JsonNode erase = pen.path("erase");
            JsonNode width = pen.path("width");
            JsonNode points = stroke.path("points");
            if (!color.isString() || !color.asString().matches("#[0-9a-fA-F]{6}")
                    || (!erase.isMissingNode() && !erase.isBoolean())
                    || !width.isIntegralNumber() || !inRange(width, 1, 20)
                    || !points.isArray() || points.isEmpty()) throw invalidRecording();

            var cleanStroke = cleanStrokes.addObject();
            cleanStroke.putObject("pen").put("color", color.asString())
                    .put("width", width.intValue()).put("erase", erase.asBoolean(false));
            var cleanPoints = cleanStroke.putArray("points");
            for (JsonNode point : points) {
                JsonNode x = point.path("x");
                JsonNode y = point.path("y");
                JsonNode time = point.path("time");
                if (++count > MAX_POINTS || !inRange(x, 0, 640) || !inRange(y, 0, 272)
                        || !inRange(time, previousTime, count == 1 ? 0 : MAX_TIME)) throw invalidRecording();
                previousTime = time.doubleValue();
                cleanPoints.addObject().put("x", x.doubleValue()).put("y", y.doubleValue()).put("time", previousTime);
            }
        }
        return json.createObjectNode().put("version", 1).set("strokes", cleanStrokes).toString();
    }

    private static boolean inRange(JsonNode node, double min, double max) {
        return node.isNumber() && node.doubleValue() >= min && node.doubleValue() <= max;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static ResponseStatusException invalidRecording() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "사인 경로를 확인해 주세요.");
    }
}
