package com.project.sign.sign.service;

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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class SignService {

    private final SignatureRepository signatureRepository;
    private final SignRequestRepository signRequestRepository;
    private final MemberRepository memberRepository;

    /**
     * - 사인 요청
     * 팬 -> 크리에이터 에게 사인 요청
     * - SignRequest 테이블에 등록
     * - 추후 크리에이터가 자신의 사인 요청 목록 조회 가능
     * Todo 만약 요청이 여러번 온다면 어떻게 해결..?
     */
    @Transactional
    public void signRequest(SignRequestDto signRequestDto, Long fanId, Long creatorId) {

        Member creator = memberRepository.findById(creatorId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 크리에이터입니다.")
        );

        Member fan = memberRepository.findById(fanId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 팬입니다.")
        );

        creator.hasRole(Role.CREATOR);

        String name = signRequestDto.nickname() != null ? signRequestDto.nickname() : fan.getNickname();

        SignRequest signRequest = new SignRequest(
                fan,
                creator,
                name,
                signRequestDto.cheerLetter(),
                signRequestDto.fanLetter()
        );

        signRequestRepository.save(signRequest);
    }

    /**
     * 크리에이터에게 온 사인 요청 조회
     */
    @Transactional(readOnly = true)
    public List<SignRequest> findAllByCreatorId(Long creatorId, Status status) {

        Member creator = memberRepository.findById(creatorId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 크리에이터입니다.")
        );
        creator.hasRole(Role.CREATOR);

        return signRequestRepository.findAllByCreatorIdAndStatus(creatorId, status);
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
    public List<SignatureResponse> findAllSignatureByOwnerId(Long ownerId) {
        return signatureRepository.findAllByOwnerId(ownerId);
    }

    /**
     * 유저가 요청한 사인 목록 조회
     */
    @Transactional(readOnly = true)
    public List<SignatureRequestResponseDto> findAllSignRequest(Long fanId){
        return signRequestRepository.findAllByRequestList(fanId);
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

        return SignatureResponse.from(
                signature.getId(),
                signature.getSignImage(),
                signature.getDescription(),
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

        // 사인 설명 (메모)
        if (signatureUpdateRequest.description() != null) {
            signature.changeDescription(signatureUpdateRequest.description());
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
    @Transactional
    public void gift(SignGiftRequest signGiftRequest, Long creatorId, Long signRequestId) {

        // 현재 작업하는 크리에이터 조회
        Member creator = memberRepository.findById(creatorId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 크리에이터입니다.")
        );

        // ROLE이 크리에이터가 맞는지 확인
        creator.hasRole(Role.CREATOR, "크리에이터만 선물할 수 있습니다.");

        // 팬이 요청한 사인 조회
        SignRequest signRequest = signRequestRepository.findById(signRequestId).orElseThrow(
                () -> new NotFoundException("찾을 수 없는 요청입니다.")
        );

        // 1. 팬이 사인을 요청한 크리에이터와 현재 작업하는 크리에이터가 맞는지
        // 2. 현재 사인 요청의 상태가 대기 상태인지 확인
        if (!signRequest.isEqualsCreator(creator) && signRequest.getStatus() == Status.PENDING) {
            throw new IllegalArgumentException("사인을 선물 할 수 없는 상태입니다.");
        }

        Member fan = memberRepository.getReferenceById(signRequest.getFan().getId());

        // 선물할 사인 생성
        Signature signature = new Signature(
                signGiftRequest.message(),
                creator,
                fan,
                signGiftRequest.image(),
                signGiftRequest.drawing_path()
        );

        signRequest.changeStatus(Status.RESOLVE);
        signatureRepository.save(signature);
    }

    /**
     * 크리에이터가 받은 사인 요청 거부
     */
    @Transactional
    public void rejectSignRequest(Long creatorId, Long signRequestId){

        SignRequest signRequest = signRequestRepository.findById(signRequestId).orElseThrow(
                ()-> new NotFoundException("찾을 수 없는 요청입니다.")
        );

        Member creator = memberRepository.getReferenceById(creatorId);

        // 이 요청을 처리할 크리에이터와 거부할 사인 요청의 크리에이터가 같은지 확인
        if(!signRequest.isEqualsCreator(creator)){
            throw new ForbiddenException("처리할 권한이 없습니다.");
        }

        signRequest.changeStatus(Status.REJECT);
    }

    private Signature findByIdOrElseThrowException(Long signId) {
        return signatureRepository.findById(signId)
                .orElseThrow(() ->
                        new NotFoundException("사인을 찾을 수 없습니다.")
                );
    }
}
