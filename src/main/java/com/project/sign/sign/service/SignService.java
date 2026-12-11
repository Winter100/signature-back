package com.project.sign.sign.service;

import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.security.errors.ForbiddenException;
import com.project.sign.security.errors.NotFoundException;
import com.project.sign.sign.dtos.*;
import com.project.sign.sign.entities.Point;
import com.project.sign.sign.entities.SignRequest;
import com.project.sign.sign.entities.Signature;
import com.project.sign.sign.entities.Status;
import com.project.sign.sign.repository.SignRequestRepository;
import com.project.sign.sign.repository.SignatureRepository;
import com.project.sign.storage.service.ImageUploadService;
import com.project.sign.storage.service.MemberImageStorage;
import com.project.sign.storage.service.SignatureImageStorage;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class SignService {

    private static final ZoneId REQUEST_ZONE = ZoneId.of("Asia/Seoul");
    private static final String LEGACY_PNG_PREFIX = "data:image/png;base64,";
    private static final byte[] PNG_MAGIC = HexFormat.of().parseHex("89504e470d0a1a0a");

    private final SignatureRepository signatureRepository;
    private final SignRequestRepository signRequestRepository;
    private final MemberRepository memberRepository;
    private final MemberImageUrls imageUrls;
    private final SignatureImageStorage signatureImages;
    private final TransactionTemplate transactions;
    private final EntityManager entityManager;

    /**
     * - 사인 요청
     * 팬 -> 크리에이터 에게 사인 요청
     */
    @Transactional
    public void signRequest(SignRequestDto signRequestDto, Long fanId, Long creatorId) {
        if (fanId.equals(creatorId)) throw new SelfSignRequestException();

        Member creator = memberRepository.findActiveByIdForUpdate(creatorId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 크리에이터입니다.")
        );

        Member fan = memberRepository.findById(fanId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 팬입니다.")
        );

        creator.hasRole(Role.CREATOR);
        if (!Boolean.TRUE.equals(creator.getAllowSign())) {
            throw new ForbiddenException("사인 요청을 받지 않는 크리에이터입니다.");
        }

        String name = signRequestDto.nickname() != null ? signRequestDto.nickname() : fan.getNickname();

        LocalDate now = LocalDate.now(REQUEST_ZONE);

        signRequestRepository.insertIfAbsent(
                fan, creator, name,
                signRequestDto.signInscription(), signRequestDto.messageToCreator(), now,
                Status.PENDING
        );
    }

    public static final class SelfSignRequestException extends ResponseStatusException {
        public SelfSignRequestException() {
            super(HttpStatus.BAD_REQUEST, "자신에게는 사인을 요청할 수 없습니다.");
        }
    }

    /**
     * 크리에이터에게 온 사인 요청 조회
     */
    @Transactional(readOnly = true)
    public List<SignatureRequestResponseCreatorDto> findAllByCreatorRequestSignList(Long creatorId, Status status) {

        Member creator = memberRepository.findById(creatorId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 크리에이터입니다.")
        );
        creator.hasRole(Role.CREATOR);

        return signRequestRepository.findAllByCreatorRequestSignList(creatorId, status).stream()
                .map(request -> new SignatureRequestResponseCreatorDto(
                        request.getId(), creatorRequestMember(request.getFan()), creatorRequestMember(request.getCreator()),
                        request.getNickname(), request.getSignInscription(), request.getMessageToCreator(),
                        request.getStatus(), request.getCreatedAt()))
                .toList();
    }

    /**
     * 유저가 요청한 사인 목록 조회
     */
    @Transactional(readOnly = true)
    public List<SignatureRequestResponseFanDto> findAllByFanRequestSignList(Long fanId) {
        return signRequestRepository.findAllByFanRequestSignList(fanId, List.of(Status.PENDING, Status.REJECT)).stream()
                .map(request -> new SignatureRequestResponseFanDto(
                        request.getId(), fanRequestMember(request.getFan()), fanRequestMember(request.getCreator()),
                        request.getNickname(), request.getSignInscription(), request.getMessageToCreator(), request.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public TodaySignRequestResponse findTodayRequest(Long fanId, Long creatorId) {
        TodaySignRequestResponse.SubmittedRequest request = signRequestRepository
                .findByFan_IdAndCreator_IdAndRequestAt(fanId, creatorId, LocalDate.now(REQUEST_ZONE))
                .map(saved -> new TodaySignRequestResponse.SubmittedRequest(
                        saved.getId(),
                        new TodaySignRequestResponse.Creator(saved.getCreator().getId(), saved.getCreator().getNickname(),
                                visibleRole(saved.getCreator())),
                        saved.getNickname(), saved.getSignInscription(), saved.getMessageToCreator(), saved.getCreatedAt()))
                .orElse(null);
        return new TodaySignRequestResponse(request);
    }

    private SignatureRequestResponseCreatorDto.SimpleMember creatorRequestMember(Member member) {
        return new SignatureRequestResponseCreatorDto.SimpleMember(
                member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()), visibleRole(member));
    }

    private SignatureRequestResponseFanDto.SimpleMember fanRequestMember(Member member) {
        return new SignatureRequestResponseFanDto.SimpleMember(
                member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()), visibleRole(member));
    }

    private Role visibleRole(Member member) {
        return member.getDeletedAt() == null ? member.getRole() : null;
    }

    /**
     * 보관중인 사인 선물
     * Todo
     */
    @Transactional
    public void mySignGift(Long signId, Long ownerId, Long fanId) {

        Signature signature = findByIdOrElseThrowException(signId);

        if (signature.isOwner(ownerId)) {
            throw new ForbiddenException("선물 권한이 없습니다.");
        }

        Member fan = memberRepository.findById(fanId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 팬입니다.")
        );

        signature.changeOwner(fan);
    }

    /**
     * 유저가 보관중인 모든 목록 조회
     */
    @Transactional(readOnly = true)
    public List<StoredSignatureResponse> findAllSignatureByOwnerId(Long ownerId) {
        List<Signature> signatures = signatureRepository.findStoredByOwnerId(ownerId);
        List<Long> creatorIds = signatures.stream().map(Signature::getCreatorId).distinct().toList();
        Map<Long, Member> creators = memberRepository.findAllById(creatorIds).stream()
                .collect(Collectors.toMap(Member::getId, Function.identity()));
        return signatures.stream()
                .map(signature -> storedSignature(signature, creators.get(signature.getCreatorId())))
                .toList();
    }

    private StoredSignatureResponse storedSignature(Signature signature, Member creator) {
        String creatorNickname = signature.getCreatorNickname();
        if (creatorNickname == null && creator != null) {
            creatorNickname = creator.getNickname();
        }
        boolean hasActiveCreator = creator != null && creator.getDeletedAt() == null;
        var profile = new SignatureRequestResponseFanDto.SimpleMember(
                signature.getCreatorId(),
                hasActiveCreator ? creator.getNickname() : creatorNickname,
                hasActiveCreator ? imageUrls.profile(creator.getProfileImageKey()) : null,
                hasActiveCreator ? creator.getRole() : null);
        return new StoredSignatureResponse(
                signature.getId(), signature.getSignImage(), signature.getImageKey(),
                signature.getDescription(), signature.getMessage(), signature.getCreatedAt(),
                signature.getUpdatedAt(), signature.isPublicStatus(), signature.getRecipientNickname(),
                creatorNickname, profile);
    }

    /**
     * 사인 상세 조회
     */
    @Transactional(readOnly = true)
    public SignatureResponse findById(Long ownerId, Long signatureId) {

        Signature signature = signatureRepository.findById(signatureId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 사인 입니다.")
        );

        if (!signature.isPublicStatus()) {
            if (ownerId == null || !signature.isOwner(ownerId)) {
                throw new ForbiddenException("사인을 조회할 권한이 없습니다.");
            }
        }

        return new SignatureResponse(
                signature.getId(),
                signature.getSignImage(),
                signature.getImageKey(),
                signature.getDescription(),
                signature.getMessage(),
                signature.getCreatedAt(),
                signature.getUpdatedAt(),
                signature.isPublicStatus()
        );
    }

    /**
     * 사인 수정
     * - 사인의 소유자만 사인 설명 및 공개여부 변경 가능
     */
    @Transactional
    public void update(SignatureUpdateRequest signatureUpdateRequest, Long signId, Long ownerId) {

        Signature signature = findByIdOrElseThrowException(signId);

        // 사인의 소유자인지 확인
        if (!signature.isOwner(ownerId)) {
            throw new ForbiddenException("소유자만 수정할 수 있습니다.");
        }

        if (signature.getDeletedAt() != null) {
            throw new NotFoundException("사인을 찾을 수 없습니다.");
        }

        if (signatureUpdateRequest.description() != null) {
            String description = signatureUpdateRequest.description().strip();
            signature.changeDescription(description.isEmpty() ? null : description);
        }

        // 사인 공개여부
        if (signatureUpdateRequest.publicStatus() != null) {
            signature.changePublicStatus(signatureUpdateRequest.publicStatus());
        }
    }

    /**
     * 사인 삭제
     * - 소유주가 보관중인 사인 삭제 가능
     */
    @Transactional
    public void remove(Long signatureId, Long ownerId) {

        Signature signature = findByIdOrElseThrowException(signatureId);

        if (!signature.isOwner(ownerId)) {
            throw new ForbiddenException("사인 소유자가 아닙니다.");
        }

        // 소프트 삭제 (삭제일만 기록)
        signature.remove();
    }

    /**
     * 크리에이터가 그동한 선물한 사인 리스트 조회
     * 1. creator는 본인이지만 owner는 다른 사람인걸 조회
     * Todo
     */
    public List<SignatureGiftResponse> findAllGiftList(Long creatorId) {
        return signatureRepository.findAllByGift(creatorId);
    }

    @Transactional(readOnly = true)
    public SentGiftPage sentGifts(Long creatorId, int page, int size) {
        requireSentGiftCreator(creatorId);
        if (page < 0 || size < 1 || size > 50 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "페이지 범위가 올바르지 않습니다.");
        }
        Page<SentGiftPage.Summary> result = signatureRepository.findSentGifts(creatorId, PageRequest.of(page, size));
        return new SentGiftPage(result.getContent(), result.getTotalElements(), page, size, result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public SentGiftPage.Detail sentGiftDetail(Long creatorId, Long signatureId) {
        Signature gift = findSentGift(creatorId, signatureId);
        if (gift.getDeletedAt() != null) return new SentGiftPage.Detail(null, false, true);
        return new SentGiftPage.Detail(gift.getMessage(), gift.getImageKey() != null || hasLegacyPng(gift), false);
    }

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

    private Signature findSentGift(Long creatorId, Long signatureId) {
        requireSentGiftCreator(creatorId);
        return signatureRepository.findSentGift(creatorId, signatureId)
                .orElseThrow(() -> new NotFoundException("선물한 사인을 찾을 수 없습니다."));
    }

    private void requireSentGiftCreator(Long creatorId) {
        Member creator = memberRepository.findByIdAndDeletedAtIsNull(creatorId)
                .orElseThrow(() -> new NotFoundException("찾을 수 없는 크리에이터입니다."));
        creator.hasRole(Role.CREATOR, "크리에이터만 선물 내역을 조회할 수 있습니다.");
    }

    private boolean hasLegacyPng(Signature gift) {
        return gift.getSignImage() != null && gift.getSignImage().startsWith(LEGACY_PNG_PREFIX);
    }

    private NotFoundException missingSentGiftImage() {
        return new NotFoundException("사인 이미지를 찾을 수 없습니다.");
    }

    /**
     * 사인 경로 조회
     */
    @Transactional(readOnly = true)
    public List<Point> findDrawingPath(Long signId) {
        return signatureRepository.findDrawingPathBySignatureId(signId);
    }

    /**
     * 크리에이터가 받은 사인 요청에서 사인 선물
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void gift(SignGiftRequest gift, Long creatorId, Long signRequestId) {
        transactions.executeWithoutResult(transaction -> {
            Member creator = requireActiveCreator(creatorId);
            SignRequest request = requirePendingRequest(creator, signRequestRepository.findById(signRequestId));
            // The HTTP persistence context can outlive both transactions. Reload both rows after R2 preparation.
            entityManager.detach(request);
            entityManager.detach(creator);
        });

        signatureImages.prepare(creatorId, gift.imageKey());

        transactions.executeWithoutResult(transaction -> {
            Member creator = lockActiveCreator(creatorId);
            SignRequest signRequest = findPendingRequestForUpdate(creator, signRequestId);
            Member fan = signRequest.getFan();
            String nickname = signRequest.getNickname();
            String recipient = nickname == null || nickname.isBlank() ? fan.getNickname() : nickname.strip();

            signatureImages.attach(creatorId, gift.imageKey());
            signatureRepository.save(Signature.gift(recipient, gift.message(), creator, fan, gift.imageKey()));
            signRequest.changeStatus(Status.RESOLVE);
        });
    }

    private Member requireActiveCreator(Long creatorId) {
        Member creator = memberRepository.findByIdAndDeletedAtIsNull(creatorId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 크리에이터입니다.")
        );
        creator.hasRole(Role.CREATOR, "크리에이터만 사인 요청을 처리할 수 있습니다.");
        return creator;
    }

    /**
     * 크리에이터가 받은 사인 요청 거부
     */
    @Transactional
    public void rejectSignRequest(Long creatorId, Long signRequestId) {
        Member creator = lockActiveCreator(creatorId);
        findPendingRequestForUpdate(creator, signRequestId).changeStatus(Status.REJECT);
    }

    private Member lockActiveCreator(Long creatorId) {
        Member creator = memberRepository.findActiveByIdForUpdate(creatorId)
                .orElseThrow(() -> new NotFoundException("찾을 수 없는 크리에이터입니다."));
        creator.hasRole(Role.CREATOR, "크리에이터만 사인 요청을 처리할 수 있습니다.");
        return creator;
    }

    private SignRequest findPendingRequestForUpdate(Member creator, Long signRequestId) {
        return requirePendingRequest(creator, signRequestRepository.findByIdForUpdate(signRequestId));
    }

    private SignRequest requirePendingRequest(Member creator, Optional<SignRequest> request) {
        SignRequest signRequest = request.orElseThrow(
                () -> new NotFoundException("찾을 수 없는 요청입니다.")
        );
        if (!signRequest.isCreator(creator)) {
            throw new ForbiddenException("처리할 권한이 없습니다.");
        }
        if (signRequest.getStatus() != Status.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리된 사인 요청입니다.");
        }
        return signRequest;
    }

    private Signature findByIdOrElseThrowException(Long signId) {
        return signatureRepository.findById(signId)
                .orElseThrow(() ->
                        new NotFoundException("사인을 찾을 수 없습니다.")
                );
    }
}
