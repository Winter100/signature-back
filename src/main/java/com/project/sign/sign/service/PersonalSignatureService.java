package com.project.sign.sign.service;

import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.repository.MemberActivityRepository;
import com.project.sign.member.dtos.RecentActivity;
import com.project.sign.member.entities.MemberActivity;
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
import java.util.Objects;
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
    private final MemberActivityRepository activities;
    private final SignatureImageStorage images;
    private final TransactionTemplate transactions;
    private final JsonMapper json;

    /** 회원이 소유한 개인 사인 목록을 조회합니다. */
    public List<Summary> list(Long ownerId) {
        return signatures.findSummaries(ownerId).stream()
                .map(row -> new Summary(row.getId(), row.getTitle(), row.getDescription(), row.getCreatedAt(),
                        Boolean.TRUE.equals(row.getRepresentative()), row.getHasRecording()))
                .toList();
    }

    /** 소유한 개인 사인의 상세 정보와 그리기 기록을 조회합니다. */
    public Detail detail(Long ownerId, Long id) {
        PersonalSignature sign = findOwned(ownerId, id);
        return new Detail(id, sign.getTitle(), sign.getDescription(), sign.getRecording() == null ? null : json.readTree(sign.getRecording()));
    }

    /** 검증한 그리기 기록과 이미지를 개인 사인으로 저장합니다. */
    public Long create(Long ownerId, UUID key, boolean representative, JsonNode recording,
                       String title, String description) {
        String path = validateRecording(recording);
        images.prepare(ownerId, key);
        return transactions.execute(status -> {
            lockOwner(ownerId);
            images.attach(ownerId, key);
            PersonalSignature signature = signatures.save(new PersonalSignature(
                    ownerId, key, path, cleanMetadata(title), cleanMetadata(description)));
            if (representative) replaceRepresentative(ownerId, signature.getId());
            activities.save(new MemberActivity(ownerId, representative
                    ? RecentActivity.Type.PERSONAL_SIGNATURE_SAVED_AS_REPRESENTATIVE
                    : RecentActivity.Type.PERSONAL_SIGNATURE_SAVED));
            return signature.getId();
        });
    }

    /** 개인 사인의 제목과 설명을 변경합니다. */
    @Transactional
    public void update(Long ownerId, Long id, String title, String description) {
        lockOwner(ownerId);
        PersonalSignature signature = findOwned(ownerId, id);
        String normalizedTitle = cleanMetadata(title);
        String normalizedDescription = cleanMetadata(description);
        if (Objects.equals(signature.getTitle(), normalizedTitle)
                && Objects.equals(signature.getDescription(), normalizedDescription)) return;
        signature.updateMetadata(normalizedTitle, normalizedDescription);
        activities.save(new MemberActivity(ownerId, RecentActivity.Type.PERSONAL_SIGNATURE_UPDATED));
    }

    /** 개인 사인을 삭제합니다. */
    @Transactional
    public void delete(Long ownerId, Long id) {
        lockOwner(ownerId);
        signatures.delete(findOwned(ownerId, id));
        activities.save(new MemberActivity(ownerId, RecentActivity.Type.PERSONAL_SIGNATURE_DELETED));
    }

    /** 지정한 개인 사인을 대표 사인으로 설정합니다. */
    @Transactional
    public void setRepresentative(Long ownerId, Long id) {
        lockOwner(ownerId);
        if (Boolean.TRUE.equals(findOwned(ownerId, id).getRepresentative())) return;
        replaceRepresentative(ownerId, id);
        activities.save(new MemberActivity(ownerId, RecentActivity.Type.REPRESENTATIVE_SIGNATURE_SET));
    }

    /** 지정한 개인 사인의 대표 표시를 해제합니다. */
    @Transactional
    public void clearRepresentative(Long ownerId, Long id) {
        lockOwner(ownerId);
        findOwned(ownerId, id).clearRepresentative();
    }

    /** 회원이 소유한 개인 사인을 찾습니다. */
    private PersonalSignature findOwned(Long ownerId, Long id) {
        return signatures.findByIdAndOwnerId(id, ownerId).orElseThrow(PersonalSignatureService::notFound);
    }

    /** 제목이나 설명의 양끝 공백을 정리합니다. */
    private static String cleanMetadata(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /** 개인 사인 소유자의 회원 행을 잠급니다. */
    private void lockOwner(Long ownerId) {
        members.findActiveByIdForUpdate(ownerId).orElseThrow(PersonalSignatureService::notFound);
    }

    /** 기존 대표 사인을 해제하고 지정한 사인을 대표로 설정합니다. */
    private void replaceRepresentative(Long ownerId, Long id) {
        signatures.clearRepresentative(ownerId);
        if (signatures.setRepresentative(id, ownerId) != 1) throw notFound();
    }

    /** 그리기 기록의 형식을 검증하고 JSON 문자열로 변환합니다. */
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

    /** 값이 숫자이고 지정 범위에 속하는지 검사합니다. */
    private static boolean inRange(JsonNode node, double min, double max) {
        return node.isNumber() && node.doubleValue() >= min && node.doubleValue() <= max;
    }

    /** 개인 사인을 찾을 수 없다는 예외를 생성합니다. */
    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    /** 유효하지 않은 그리기 기록을 나타내는 예외를 생성합니다. */
    private static ResponseStatusException invalidRecording() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "사인 경로를 확인해 주세요.");
    }
}
