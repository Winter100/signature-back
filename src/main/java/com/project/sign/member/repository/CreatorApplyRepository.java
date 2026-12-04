package com.project.sign.member.repository;

import com.project.sign.member.entities.CreatorApply;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CreatorApplyRepository extends JpaRepository<CreatorApply, Long> {

    Boolean existsByMemberId(Long memberId);


    @Modifying
    @Query(value = """
            insert into creator_apply
                  (member_id, name, created_at, homepage, email, status)
            values
                  (:memberId,:name, CURRENT_TIMESTAMP, :homepage, :email, :applyStatus)
            on conflict (member_id) do nothing
            """, nativeQuery = true)
    void insertCreatorApply(
            @Param("memberId") Long memberId,
            @Param("name") String name,
            @Param("homepage") String homepage,
            @Param("email") String email,
            @Param("applyStatus") String applyStatus
    );
}
