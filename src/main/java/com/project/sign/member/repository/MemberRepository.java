package com.project.sign.member.repository;

import com.project.sign.member.dtos.AllowSignCreatorResponse;
import com.project.sign.member.entities.Member;
import com.project.sign.member.entities.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {
    Optional<Member> findByEmailAndDeletedAtIsNull(String email);

    Optional<Member> findByIdAndDeletedAtIsNull(Long id);

    Optional<Member> findByNickname(String nickname);

    @Query("""
            select new com.project.sign.member.dtos.AllowSignCreatorResponse(
                        m.id, m.nickname, m.profileImage, m.role
                        )
            from Member m
            where m.allowSign = :allow
            and m.role = :role
            and m.deletedAt is null
            """)
    List<AllowSignCreatorResponse> findAllByAllowAndRole(Boolean allow, Role role);
}
