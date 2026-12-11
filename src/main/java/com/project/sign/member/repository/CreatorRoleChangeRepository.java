package com.project.sign.member.repository;

import com.project.sign.member.entities.CreatorRoleChange;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CreatorRoleChangeRepository extends JpaRepository<CreatorRoleChange, Long> {
    boolean existsByMemberId(Long memberId);
    List<CreatorRoleChange> findByMemberIdOrderByChangedAtDescIdDesc(Long memberId);
}
