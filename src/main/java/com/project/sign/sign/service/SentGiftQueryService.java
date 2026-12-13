package com.project.sign.sign.service;

import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.security.errors.NotFoundException;
import com.project.sign.sign.dtos.SentGiftPage;
import com.project.sign.sign.entities.Signature;
import com.project.sign.sign.repository.SignatureRepository;
import com.project.sign.storage.service.ImageUploadService;
import com.project.sign.storage.service.MemberImageStorage;
import com.project.sign.storage.service.SignatureImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class SentGiftQueryService {
    private static final String LEGACY_PNG_PREFIX = "data:image/png;base64,";
    private static final byte[] PNG_MAGIC = HexFormat.of().parseHex("89504e470d0a1a0a");

    private final SignatureRepository signatureRepository;
    private final MemberRepository memberRepository;
    private final SignatureImageStorage signatureImages;

    /** 크리에이터가 보낸 선물 사인을 페이지 단위로 조회합니다. */
    @Transactional(readOnly = true)
    public SentGiftPage sentGifts(Long creatorId, int page, int size) {
        requireSentGiftCreator(creatorId);
        if (page < 0 || size < 1 || size > 50 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "페이지 범위가 올바르지 않습니다.");
        }
        Page<SentGiftPage.Summary> result = signatureRepository.findSentGifts(creatorId, PageRequest.of(page, size));
        return new SentGiftPage(result.getContent(), result.getTotalElements(), page, size, result.getTotalPages());
    }

    /** 크리에이터가 보낸 선물 사인의 상세 정보를 조회합니다. */
    @Transactional(readOnly = true)
    public SentGiftPage.Detail sentGiftDetail(Long creatorId, Long signatureId) {
        Signature gift = findSentGift(creatorId, signatureId);
        if (gift.getDeletedAt() != null) return new SentGiftPage.Detail(null, false, true);
        return new SentGiftPage.Detail(gift.getMessage(), gift.getImageKey() != null || hasLegacyPng(gift), false);
    }

    /** 크리에이터가 보낸 선물 사인의 이미지 데이터를 읽습니다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MemberImageStorage.Image sentGiftImage(Long creatorId, Long signatureId) {
        Signature gift = findSentGift(creatorId, signatureId);
        if (gift.getDeletedAt() != null) throw missingSentGiftImage();
        if (gift.getImageKey() != null) return signatureImages.readGiftImage(gift.getImageKey());
        if (!hasLegacyPng(gift)) throw missingSentGiftImage();

        String encoded = gift.getSignImage().substring(LEGACY_PNG_PREFIX.length());
        if (encoded.length() > 4 * ((ImageUploadService.MAX_BYTES + 2) / 3)) throw missingSentGiftImage();
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException exception) {
            throw missingSentGiftImage();
        }
        if (bytes.length < PNG_MAGIC.length || bytes.length > ImageUploadService.MAX_BYTES ||
                !Arrays.equals(bytes, 0, PNG_MAGIC.length, PNG_MAGIC, 0, PNG_MAGIC.length)) {
            throw missingSentGiftImage();
        }
        return new MemberImageStorage.Image("image/png", bytes);
    }

    /** 지정한 크리에이터가 보낸 선물 사인을 찾습니다. */
    private Signature findSentGift(Long creatorId, Long signatureId) {
        requireSentGiftCreator(creatorId);
        return signatureRepository.findSentGift(creatorId, signatureId)
                .orElseThrow(() -> new NotFoundException("선물한 사인을 찾을 수 없습니다."));
    }

    /** 발신 선물을 조회할 수 있는 크리에이터인지 확인합니다. */
    private void requireSentGiftCreator(Long creatorId) {
        Member creator = memberRepository.findByIdAndDeletedAtIsNull(creatorId)
                .orElseThrow(() -> new NotFoundException("찾을 수 없는 크리에이터입니다."));
        creator.hasRole(Role.CREATOR, "크리에이터만 선물 내역을 조회할 수 있습니다.");
    }

    /** 기존 사인 이미지 데이터에 PNG 헤더가 있는지 확인합니다. */
    private boolean hasLegacyPng(Signature gift) {
        return gift.getSignImage() != null && gift.getSignImage().startsWith(LEGACY_PNG_PREFIX);
    }

    /** 선물 사인 이미지를 찾을 수 없다는 예외를 생성합니다. */
    private NotFoundException missingSentGiftImage() {
        return new NotFoundException("사인 이미지를 찾을 수 없습니다.");
    }
}
