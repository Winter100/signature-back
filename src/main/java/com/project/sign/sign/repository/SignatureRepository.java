package com.project.sign.sign.repository;

import com.project.sign.sign.dtos.SignatureGiftResponse;
import com.project.sign.sign.dtos.SignatureResponse;
import com.project.sign.sign.entities.Point;
import com.project.sign.sign.entities.Signature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SignatureRepository extends JpaRepository<Signature, Long> {

    // 소유자의 아이디로 보관중인 모든 사인 조회 (삭제 예정 포함)
    @Query(value = """
            select new com.project.sign.sign.dtos.SignatureResponse(
            s.id, s.signImage, s.description,
            s.createdAt, s.updatedAt, s.publicStatus
            )
            from Signature s
            where s.owner.id = :ownerId
            order by s.deletedAt desc nulls first
            """)
    List<SignatureResponse> findAllByOwnerId(@Param("ownerId") Long ownerId);

    // 크리에이터가 선물한 모든 사인 조회
    @Query(value = """
            select new com.project.sign.sign.dtos.SignatureGiftResponse(
            s.id, s.signImage,
            s.createdAt, s.updatedAt, s.publicStatus)
            from Signature s
            where s.creator.id = :creatorId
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
