package com.project.sign.member.repository;

import com.project.sign.member.entities.MemberCreatorPlatform;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface MemberCreatorPlatformRepository extends JpaRepository<MemberCreatorPlatform, Long> {
    @EntityGraph(attributePaths = "platform")
    List<MemberCreatorPlatform> findByMember_IdIn(Collection<Long> memberIds);

    @Modifying
    @Query(value = """
delete from MemberCreatorPlatform m
where m.member.id = :memberId
""")
    int deleteAllByMemberId(@Param("memberId") Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(value = """
            select m
            from MemberCreatorPlatform m
            where m.member.id = :creatorId
            """)
    List<MemberCreatorPlatform> findByIdForUpdate(@Param("creatorId") Long creatorId);

    @Modifying
    @Query(value = """
            insert into member_creator_platforms(creator_id, platform)
            values (:creatorId, :platform)
            on conflict (creator_id, platform) do nothing
            """, nativeQuery = true)
    void insertPlatForms(
            @Param("creatorId") Long creatorId,
            @Param("platform") String platform);


}
