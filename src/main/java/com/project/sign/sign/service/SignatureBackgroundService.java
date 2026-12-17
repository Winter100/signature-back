package com.project.sign.sign.service;

import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.sign.dtos.BackgroundDesign;
import com.project.sign.sign.entities.SignatureBackground;
import com.project.sign.sign.repository.SignatureBackgroundRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SignatureBackgroundService {
    public record Background(Long id, String title, BackgroundDesign design, Instant createdAt, Instant updatedAt) {
        static Background from(SignatureBackground entity) {
            return new Background(entity.getId(), entity.getTitle(), entity.getDesign(),
                    entity.getCreatedAt(), entity.getUpdatedAt());
        }
    }

    private final SignatureBackgroundRepository backgrounds;
    private final MemberRepository members;

    @Transactional(readOnly = true)
    public List<Background> list(Long creatorId) {
        requireCreator(members.findByIdAndDeletedAtIsNull(creatorId)
                .orElseThrow(this::memberNotFound));
        return backgrounds.findAllByOwnerIdOrderByUpdatedAtDescIdDesc(creatorId).stream()
                .map(Background::from).toList();
    }

    @Transactional
    public Background create(Long creatorId, String title, BackgroundDesign design) {
        lockCreator(creatorId);
        return Background.from(backgrounds.save(new SignatureBackground(creatorId, title.strip(), design)));
    }

    @Transactional
    public Background update(Long creatorId, Long id, String title, BackgroundDesign design) {
        lockCreator(creatorId);
        SignatureBackground background = findOwned(creatorId, id);
        background.update(title.strip(), design);
        return Background.from(background);
    }

    @Transactional
    public void delete(Long creatorId, Long id) {
        lockCreator(creatorId);
        backgrounds.delete(findOwned(creatorId, id));
    }

    private SignatureBackground findOwned(Long creatorId, Long id) {
        return backgrounds.findByIdAndOwnerId(id, creatorId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "배경을 찾을 수 없습니다."));
    }

    private void lockCreator(Long creatorId) {
        requireCreator(members.findActiveByIdForUpdate(creatorId).orElseThrow(this::memberNotFound));
    }

    private static void requireCreator(Member member) {
        if (member.getRole() != Role.CREATOR) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "크리에이터만 배경을 관리할 수 있습니다.");
        }
    }

    private ResponseStatusException memberNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다.");
    }
}
