package com.project.sign.member.repository;

import com.project.sign.member.entities.ApplyStatus;
import com.project.sign.member.entities.CreatorApply;
import com.project.sign.member.entities.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CreatorApplyRepository extends JpaRepository<CreatorApply, Long> {

    Optional<CreatorApply> findFirstByMemberIdOrderByCreatedAtDescIdDesc(Long memberId);
    Optional<CreatorApply> findFirstByMemberIdAndStatusOrderByCreatedAtDescIdDesc(Long memberId, ApplyStatus status);
    long countByStatusAndFirstViewedAtIsNull(ApplyStatus status);

    @Query("""
            select new com.project.sign.member.repository.CreatorApplyRepository$SummaryRow(
                application.id, application.name, member.nickname, member.profileImageKey,
                member.role, application.status, application.createdAt, application.firstViewedAt)
            from CreatorApply application
            left join application.member member on member.deletedAt is null
            where application.status = :status
            order by application.createdAt desc, application.id desc
            """)
    List<SummaryRow> findSummariesByStatus(@Param("status") ApplyStatus status);

    record SummaryRow(
            Long id, String name, String currentNickname, UUID profileImageKey, Role currentRole,
            ApplyStatus status, Instant createdAt, Instant firstViewedAt
    ) {
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select application from CreatorApply application where application.id = :id")
    Optional<CreatorApply> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select application from CreatorApply application where application.id = :id and application.member.id = :memberId")
    Optional<CreatorApply> findOwnedByIdForUpdate(Long id, Long memberId);

}
