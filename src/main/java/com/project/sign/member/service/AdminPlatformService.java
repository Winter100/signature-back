package com.project.sign.member.service;

import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.entities.Platform;
import com.project.sign.member.repository.PlatformRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminPlatformService {
    private final PlatformRepository platforms;

    @Transactional(readOnly = true)
    public List<CreatorPlatformResponse> list() {
        return platforms.findAllByOrderBySortOrderAscIdAsc().stream().map(this::response).toList();
    }

    @Transactional
    public CreatorPlatformResponse add(String value) {
        List<Platform> catalog = lockCatalog();
        int nextOrder = catalog.isEmpty() ? 0 : catalog.getLast().getSortOrder() + 1;
        return saveName(new Platform(value.strip(), nextOrder));
    }

    @Transactional
    public CreatorPlatformResponse rename(Long id, String value) {
        Platform platform = findInCatalog(lockCatalog(), id);
        platform.rename(value.strip());
        return saveName(platform);
    }

    @Transactional
    public void delete(Long id) {
        platforms.delete(findInCatalog(lockCatalog(), id));
    }

    @Transactional
    public List<CreatorPlatformResponse> reorder(List<Long> expectedIds, List<Long> requestedIds) {
        List<Platform> catalog = lockCatalog();
        List<Long> currentIds = catalog.stream().map(Platform::getId).toList();
        if (!currentIds.equals(expectedIds)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "플랫폼 목록이 변경되었습니다.");
        }
        if (currentIds.size() != requestedIds.size() || !new HashSet<>(currentIds).equals(new HashSet<>(requestedIds))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "모든 플랫폼을 한 번씩 지정해 주세요.");
        }

        Map<Long, Platform> byId = catalog.stream().collect(Collectors.toMap(Platform::getId, Function.identity()));
        for (int position = 0; position < requestedIds.size(); position++) {
            byId.get(requestedIds.get(position)).moveTo(position);
        }
        return requestedIds.stream().map(byId::get).map(this::response).toList();
    }

    private List<Platform> lockCatalog() {
        platforms.findAllForUpdate();
        return platforms.findAllByOrderBySortOrderAscIdAsc();
    }

    private Platform findInCatalog(List<Platform> catalog, Long id) {
        return catalog.stream().filter(platform -> platform.getId().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "플랫폼을 찾을 수 없습니다."));
    }

    private CreatorPlatformResponse saveName(Platform platform) {
        try {
            return response(platforms.saveAndFlush(platform));
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 등록된 플랫폼 이름입니다.", error);
        }
    }

    private CreatorPlatformResponse response(Platform platform) {
        return new CreatorPlatformResponse(platform.getId(), platform.getValue());
    }
}
