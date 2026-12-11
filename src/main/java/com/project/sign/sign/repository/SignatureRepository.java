package com.project.sign.sign.repository;

import com.project.sign.member.dtos.RecentActivity;
import com.project.sign.sign.dtos.SignatureGiftResponse;
import com.project.sign.sign.dtos.SentGiftPage;
import com.project.sign.sign.entities.Point;
import com.project.sign.sign.entities.Signature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface SignatureRepository extends JpaRepository<Signature, Long> {

    @Query(value = """
            select s from Signature s
            where s.owner.id = :ownerId and s.deletedAt is null
            order by s.createdAt desc, s.id desc
            """)
    List<Signature> findStoredByOwnerId(@Param("ownerId") Long ownerId);

    @Query("""
            select s.imageKey from Signature s
            where s.id = :signatureId and s.owner.id = :ownerId and s.deletedAt is null
            """)
    Optional<UUID> findOwnedImageKey(Long signatureId, Long ownerId);

    @Query("""
            select count(s) from Signature s
            where s.creatorId = :creatorId and s.owner.id <> :creatorId
            """)
    long countSentGifts(Long creatorId);

    @Query("""
            select new com.project.sign.sign.repository.SignatureRepository$ReceivedGiftCounts(
                count(s), count(s.deletedAt))
            from Signature s
            where s.owner.id = :ownerId and s.creatorId <> :ownerId
            """)
    ReceivedGiftCounts countReceivedGifts(Long ownerId);

    record ReceivedGiftCounts(long total, long deleted) {}

    boolean existsByImageKey(UUID imageKey);

    @Query("""
            select new com.project.sign.member.dtos.RecentActivity$Source(
                s.id, coalesce(sender.nickname, s.creatorNickname), s.createdAt)
            from Signature s
            left join Member sender on sender.id = s.creatorId and sender.deletedAt is null
            where s.owner.id = :memberId and s.creatorId <> :memberId and s.deletedAt is null
            order by s.createdAt desc, s.id desc
            """)
    List<RecentActivity.Source> findRecentReceived(Long memberId, Pageable limit);

    @Query(value = """
            select new com.project.sign.sign.dtos.SentGiftPage$Summary(
                s.id, case when fan.deletedAt is null then fan.nickname else null end,
                s.recipientNickname, s.createdAt, case when s.deletedAt is not null then true else false end)
            from Signature s join s.owner fan
            where s.creatorId = :creatorId and fan.id <> :creatorId
            order by s.createdAt desc, s.id desc
            """, countQuery = """
            select count(s) from Signature s
            where s.creatorId = :creatorId and s.owner.id <> :creatorId
            """)
    Page<SentGiftPage.Summary> findSentGifts(Long creatorId, Pageable pageable);

    @Query("""
            select s from Signature s
            where s.id = :signatureId and s.creatorId = :creatorId and s.owner.id <> :creatorId
            """)
    Optional<Signature> findSentGift(Long creatorId, Long signatureId);

    // 크리에이터가 선물한 모든 사인 조회
    @Query(value = """
            select new com.project.sign.sign.dtos.SignatureGiftResponse(
            s.id, s.signImage,
            s.createdAt, s.updatedAt, s.publicStatus)
            from Signature s
            where s.creatorId = :creatorId
            and s.owner.id <> :creatorId
            and s.deletedAt is null
            """)
    List<SignatureGiftResponse> findAllByGift(@Param("creatorId") Long creatorId);

    default List<Point> findDrawingPathBySignatureId(Long signatureId) {
        return findDrawingPathRowBySignatureId(signatureId)
                .map(DrawingPathRow::points)
                .orElseGet(List::of);
    }

    @Query("""
            select new com.project.sign.sign.repository.SignatureRepository$DrawingPathRow(s.drawing_path)
            from Signature s
            where s.id = :signatureId
            """)
    Optional<DrawingPathRow> findDrawingPathRowBySignatureId(@Param("signatureId") Long signatureId);

    record DrawingPathRow(List<Point> points) {
    }
}
