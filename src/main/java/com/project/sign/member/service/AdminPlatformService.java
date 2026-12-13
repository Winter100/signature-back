package com.project.sign.member.service;

import com.project.sign.member.dtos.CreatorPlatformResponse;
import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.entities.Platform;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.member.repository.PlatformRepository;
import com.project.sign.storage.service.MemberImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AdminPlatformService {
    private final PlatformRepository platforms;
    private final MemberRepository members;
    private final MemberImageStorage images;
    private final MemberImageUrls imageUrls;
    private final TransactionTemplate transactions;

    /** 플랫폼을 표시 순서대로 조회합니다. */
    @Transactional(readOnly = true)
    public List<CreatorPlatformResponse> list() {
        return platforms.findAllByOrderBySortOrderAscIdAsc().stream().map(this::response).toList();
    }

    /** 새 플랫폼을 목록 끝에 추가합니다. */
    @Transactional
    public CreatorPlatformResponse add(String value) {
        List<Platform> catalog = lockCatalog();
        int nextOrder = catalog.isEmpty() ? 0 : catalog.getLast().getSortOrder() + 1;
        return saveName(new Platform(value.strip(), nextOrder));
    }

    /** 플랫폼 이름을 수정해 저장합니다. */
    @Transactional
    public CreatorPlatformResponse rename(Long id, String value) {
        Platform platform = findInCatalog(lockCatalog(), id);
        platform.rename(value.strip());
        return saveName(platform);
    }

    /** 플랫폼을 카탈로그에서 삭제합니다. */
    @Transactional
    public void delete(Long id) {
        Platform platform = findInCatalog(lockCatalog(), id);
        images.schedulePlatformMarkDeletion(platform.getImageKey());
        platforms.delete(platform);
    }

    /** 업로드한 이미지를 플랫폼에 연결합니다. */
    public CreatorPlatformResponse setImage(Long adminId, Long id, UUID key) {
        requireActiveAdmin(adminId);
        Platform current = platforms.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "플랫폼을 찾을 수 없습니다."));
        if (key.equals(current.getImageKey())) return response(current);
        images.preparePlatformMark(adminId, key);
        return transactions.execute(status -> {
            Platform platform = findInCatalog(lockCatalog(), id);
            if (!key.equals(platform.getImageKey())) {
                images.attachPlatformMark(adminId, key);
                images.schedulePlatformMarkDeletion(platform.getImageKey());
                platform.changeImage(key);
            }
            return response(platform);
        });
    }

    /** 플랫폼 이미지 연결을 해제하고 삭제를 예약합니다. */
    @Transactional
    public void removeImage(Long adminId, Long id) {
        requireActiveAdmin(adminId);
        Platform platform = findInCatalog(lockCatalog(), id);
        images.schedulePlatformMarkDeletion(platform.getImageKey());
        platform.changeImage(null);
    }

    /** 활성 관리자 계정인지 확인합니다. */
    private void requireActiveAdmin(Long adminId) {
        if (members.findByIdAndDeletedAtIsNull(adminId).filter(member -> member.getRole() == Role.ADMIN).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자만 플랫폼 마크를 변경할 수 있습니다.");
        }
    }

    /** 현재 목록과 요청을 비교해 플랫폼 순서를 저장합니다. */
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

    /** 플랫폼 카탈로그를 잠그고 조회합니다. */
    private List<Platform> lockCatalog() {
        platforms.findAllForUpdate();
        return platforms.findAllByOrderBySortOrderAscIdAsc();
    }

    /** 카탈로그에서 지정한 플랫폼을 찾습니다. */
    private Platform findInCatalog(List<Platform> catalog, Long id) {
        return catalog.stream().filter(platform -> platform.getId().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "플랫폼을 찾을 수 없습니다."));
    }

    /** 플랫폼 이름을 저장하며 이름 충돌을 처리합니다. */
    private CreatorPlatformResponse saveName(Platform platform) {
        try {
            return response(platforms.saveAndFlush(platform));
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 등록된 플랫폼 이름입니다.", error);
        }
    }

    /** 플랫폼 정보와 이미지 URL을 응답으로 변환합니다. */
    private CreatorPlatformResponse response(Platform platform) {
        return new CreatorPlatformResponse(platform.getId(), platform.getValue(), imageUrls.platform(platform.getImageKey()));
    }
}
