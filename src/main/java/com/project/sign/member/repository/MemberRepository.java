package com.project.sign.member.repository;


import com.project.sign.member.dtos.PlaySummaryResponse;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByEmailAndDeletedAtIsNull(String email);

    Optional<Member> findByIdAndDeletedAtIsNull(Long id);

    Page<Member> findByRoleAndDeletedAtIsNullAndNicknameContainingIgnoreCase(
            Role role, String nickname, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Member m where m.id = :id and m.deletedAt is null")
    Optional<Member> findActiveByIdForUpdate(Long id);

    @Query("""
            select m from Member m
            where m.allowSign = :allow
            and m.role = :role
            and m.deletedAt is null
            """)
    List<Member> findAllByAllowAndRole(Boolean allow, Role role);

    /**
     * 활용 요약
     */
    @Query("""
            select new com.project.sign.member.dtos.PlaySummaryResponse$Counts(
                (select count(sr) from SignRequest sr where sr.fan.id = m.id and sr.status in (
                    com.project.sign.sign.entities.Status.PENDING, com.project.sign.sign.entities.Status.REJECT)),
                (select count(s) from Signature s where s.owner.id = m.id and s.deletedAt is null),
                (select count(sr) from SignRequest sr
                    where sr.creator.id = m.id and sr.status = com.project.sign.sign.entities.Status.PENDING),
                m.role
            )
            from Member m
            where m.id = :memberId and m.deletedAt is null
            """)
    Optional<PlaySummaryResponse.Counts> getPlaySummary(@Param("memberId") Long memberId);

    boolean existsByProfileImageKey(UUID key);
    boolean existsByProfileImageKeyAndDeletedAtIsNull(UUID key);
    boolean existsByIdAndDeletedAtIsNull(Long id);
    boolean existsByIdAndProfileImageKeyAndDeletedAtIsNull(Long id, UUID key);
}
