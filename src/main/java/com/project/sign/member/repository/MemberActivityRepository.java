package com.project.sign.member.repository;

import com.project.sign.member.entities.MemberActivity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MemberActivityRepository extends JpaRepository<MemberActivity, Long> {
    List<MemberActivity> findTop5ByMemberIdOrderByOccurredAtDescIdDesc(Long memberId);
}
