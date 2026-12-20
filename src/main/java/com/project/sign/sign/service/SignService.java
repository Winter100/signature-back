package com.project.sign.sign.service;

import com.project.sign.logging.CommitLog;
import com.project.sign.member.MemberImageUrls;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import com.project.sign.member.repository.MemberRepository;
import com.project.sign.security.errors.ForbiddenException;
import com.project.sign.security.errors.NotFoundException;
import com.project.sign.sign.dtos.*;
import com.project.sign.sign.entities.SignRequest;
import com.project.sign.sign.entities.Signature;
import com.project.sign.sign.entities.Status;
import com.project.sign.sign.repository.SignRequestRepository;
import com.project.sign.sign.repository.SignatureRepository;
import com.project.sign.storage.service.SignatureImageStorage;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
@Transactional
public class SignService {

    private static final ZoneId REQUEST_ZONE = ZoneId.of("Asia/Seoul");

    private final SignatureRepository signatureRepository;
    private final SignRequestRepository signRequestRepository;
    private final MemberRepository memberRepository;
    private final MemberImageUrls imageUrls;
    private final SignatureImageStorage signatureImages;
    private final TransactionTemplate transactions;
    private final EntityManager entityManager;

    /** 사인 요청 가능 여부를 확인하고 팬의 요청을 저장합니다. */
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

        int inserted = signRequestRepository.insertIfAbsent(
                fan, creator, name,
                signRequestDto.signInscription(), signRequestDto.messageToCreator(), now,
                Status.PENDING
        );
        if (inserted == 1 && log.isInfoEnabled()) {
            signRequestRepository.findByFan_IdAndCreator_IdAndRequestAt(fanId, creatorId, now)
                    .ifPresent(request -> CommitLog.info(log,
                            "event=sign.request.submitted signRequestId={} fanId={} creatorId={} status={}",
                            request.getId(), fanId, creatorId, Status.PENDING));
        }
    }

    public static final class SelfSignRequestException extends ResponseStatusException {
        public SelfSignRequestException() {
            super(HttpStatus.BAD_REQUEST, "자신에게는 사인을 요청할 수 없습니다.");
        }
    }

    /** 크리에이터가 받은 사인 요청을 상태별로 조회합니다. */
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

    /** 팬이 보낸 사인 요청 목록을 조회합니다. */
    @Transactional(readOnly = true)
    public List<SignatureRequestResponseFanDto> findAllByFanRequestSignList(Long fanId) {
        return signRequestRepository.findAllByFanRequestSignList(fanId, List.of(Status.PENDING, Status.REJECT)).stream()
                .map(request -> new SignatureRequestResponseFanDto(
                        request.getId(), fanRequestMember(request.getFan()), fanRequestMember(request.getCreator()),
                        request.getNickname(), request.getSignInscription(), request.getMessageToCreator(), request.getCreatedAt()))
                .toList();
    }

    /** 팬이 보낸 전체 사인 요청 이력을 페이지 단위로 조회합니다. */
    @Transactional(readOnly = true)
    public SentRequestPage sentRequestHistory(Long fanId, int page, int size) {
        if (page < 0 || size < 1 || size > 50 || (long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "페이지 범위가 올바르지 않습니다.");
        }
        Page<SentRequestPage.Item> result = signRequestRepository.findSentRequestHistory(fanId, PageRequest.of(page, size));
        return new SentRequestPage(result.getContent(), result.getTotalElements(), page, size, result.getTotalPages());
    }

    /** 팬이 지정한 크리에이터에게 오늘 보낸 요청을 조회합니다. */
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

    /** 받은 사인 요청에 표시할 회원 정보를 구성합니다. */
    private SignatureRequestResponseCreatorDto.SimpleMember creatorRequestMember(Member member) {
        return new SignatureRequestResponseCreatorDto.SimpleMember(
                member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()), visibleRole(member));
    }

    /** 보낸 사인 요청에 표시할 회원 정보를 구성합니다. */
    private SignatureRequestResponseFanDto.SimpleMember fanRequestMember(Member member) {
        return new SignatureRequestResponseFanDto.SimpleMember(
                member.getId(), member.getNickname(), imageUrls.profile(member.getProfileImageKey()), visibleRole(member));
    }

    /** 탈퇴하지 않은 회원의 역할을 반환합니다. */
    private Role visibleRole(Member member) {
        return member.getDeletedAt() == null ? member.getRole() : null;
    }

    /** 소유자가 보관 중인 사인 목록을 조회합니다. */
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

    /** 보관 사인과 크리에이터 정보를 목록 응답으로 변환합니다. */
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

    /** 공개 설정과 소유권을 확인해 사인 상세를 조회합니다. */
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

    /** 소유권을 확인해 사인의 설명과 공개 설정을 수정합니다. */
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

    /** 소유권을 확인해 사인을 삭제 상태로 표시합니다. */
    @Transactional
    public void remove(Long signatureId, Long ownerId) {

        Signature signature = findByIdOrElseThrowException(signatureId);

        if (!signature.isOwner(ownerId)) {
            throw new ForbiddenException("사인 소유자가 아닙니다.");
        }

        // 소프트 삭제 (삭제일만 기록)
        signature.remove();
    }

    /** 요청을 완료하고 팬에게 전달할 사인을 저장합니다. */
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

        Long signatureId = transactions.execute(transaction -> {
            Member creator = lockActiveCreator(creatorId);
            SignRequest signRequest = findPendingRequestForUpdate(creator, signRequestId);
            Member fan = signRequest.getFan();
            String nickname = signRequest.getNickname();
            String recipient = nickname == null || nickname.isBlank() ? fan.getNickname() : nickname.strip();

            signatureImages.attach(creatorId, gift.imageKey());
            Signature signature = signatureRepository.save(
                    Signature.gift(recipient, gift.message(), creator, fan, gift.imageKey()));
            signRequest.changeStatus(Status.RESOLVE);
            return signature.getId();
        });
        log.info("event=sign.gift.completed signRequestId={} signatureId={} creatorId={} status={}",
                signRequestId, signatureId, creatorId, Status.RESOLVE);
    }

    /** 활성 상태인 크리에이터를 조회합니다. */
    private Member requireActiveCreator(Long creatorId) {
        Member creator = memberRepository.findByIdAndDeletedAtIsNull(creatorId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 크리에이터입니다.")
        );
        creator.hasRole(Role.CREATOR, "크리에이터만 사인 요청을 처리할 수 있습니다.");
        return creator;
    }

    /** 크리에이터가 받은 대기 중인 사인 요청을 거절합니다. */
    @Transactional
    public void rejectSignRequest(Long creatorId, Long signRequestId) {
        Member creator = lockActiveCreator(creatorId);
        findPendingRequestForUpdate(creator, signRequestId).changeStatus(Status.REJECT);
        CommitLog.info(log, "event=sign.request.rejected signRequestId={} creatorId={} status={}",
                signRequestId, creatorId, Status.REJECT);
    }

    /** 활성 크리에이터 회원 행을 잠급니다. */
    private Member lockActiveCreator(Long creatorId) {
        Member creator = memberRepository.findActiveByIdForUpdate(creatorId)
                .orElseThrow(() -> new NotFoundException("찾을 수 없는 크리에이터입니다."));
        creator.hasRole(Role.CREATOR, "크리에이터만 사인 요청을 처리할 수 있습니다.");
        return creator;
    }

    /** 받은 사인 요청을 잠그고 처리 가능한 상태인지 확인합니다. */
    private SignRequest findPendingRequestForUpdate(Member creator, Long signRequestId) {
        return requirePendingRequest(creator, signRequestRepository.findByIdForUpdate(signRequestId));
    }

    /** 사인 요청의 수신자와 대기 상태를 확인합니다. */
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

    /** ID로 사인을 조회하고 없으면 예외를 발생시킵니다. */
    private Signature findByIdOrElseThrowException(Long signId) {
        return signatureRepository.findById(signId)
                .orElseThrow(() ->
                        new NotFoundException("사인을 찾을 수 없습니다.")
                );
    }
}
