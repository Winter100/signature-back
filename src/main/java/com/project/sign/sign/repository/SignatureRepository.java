package com.project.sign.sign.repository;

import com.project.sign.sign.dtos.SignatureGiftResponse;
import com.project.sign.sign.entities.Point;
import com.project.sign.sign.entities.Signature;
import org.springframework.data.jpa.repository.JpaRepository;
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

    boolean existsByImageKey(UUID imageKey);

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
