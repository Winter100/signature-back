package com.project.sign.sign.repository;

import com.project.sign.member.dtos.RecentActivity;
import com.project.sign.member.entities.Member;
import com.project.sign.sign.dtos.SentRequestPage;
import com.project.sign.sign.entities.SignRequest;
import com.project.sign.sign.entities.Status;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface SignRequestRepository extends JpaRepository<SignRequest, Long> {

    @Query("""
            select new com.project.sign.member.dtos.RecentActivity$Source(
                s.id, case when recipient.deletedAt is null then recipient.nickname else null end, s.createdAt)
            from SignRequest s join s.creator recipient
            where s.fan.id = :memberId
            order by s.createdAt desc, s.id desc
            """)
    List<RecentActivity.Source> findRecentOutgoing(Long memberId, Pageable limit);

    @Query("""
            select new com.project.sign.member.dtos.RecentActivity$Source(
                s.id, case when sender.deletedAt is null then sender.nickname else null end, s.createdAt)
            from SignRequest s join s.fan sender
            where s.creator.id = :memberId
            order by s.createdAt desc, s.id desc
            """)
    List<RecentActivity.Source> findRecentIncoming(Long memberId, Pageable limit);

    interface StatusCount {
        Status getStatus();
        long getCount();
    }

    @Query("""
            select s.status as status, count(s) as count from SignRequest s
            where s.creator.id = :creatorId group by s.status
            """)
    List<StatusCount> countByCreatorAndStatus(Long creatorId);

    @Query("""
            select s.status as status, count(s) as count from SignRequest s
            where s.fan.id = :fanId group by s.status
            """)
    List<StatusCount> countByFanAndStatus(Long fanId);

    @Modifying
    @Query("""
            update SignRequest s set s.status = com.project.sign.sign.entities.Status.REJECT
            where s.creator.id = :creatorId and s.status = com.project.sign.sign.entities.Status.PENDING
            """)
    int closePendingByCreator(Long creatorId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SignRequest s where s.id = :id")
    Optional<SignRequest> findByIdForUpdate(Long id);

    @Query(value = """
            select s from SignRequest s
            join fetch s.fan
            join fetch s.creator
            where s.creator.id = :creatorId
            and s.status = :status
            order by s.createdAt asc, s.id desc
            """)
    List<SignRequest> findAllByCreatorRequestSignList(Long creatorId, Status status);

    Optional<SignRequest> findByFan_IdAndCreator_IdAndRequestAt(Long fanId, Long creatorId, LocalDate requestAt);


    @Query(value = """
            select s from SignRequest s
            join fetch s.fan
            join fetch s.creator
            where s.fan.id = :fanId
            and s.status in :statuses
            order by s.createdAt desc, s.id desc
            """)
    List<SignRequest> findAllByFanRequestSignList(Long fanId, List<Status> statuses);

    @Query(value = """
            select new com.project.sign.sign.dtos.SentRequestPage$Item(
                s.id, case when creator.deletedAt is null then creator.nickname else null end,
                s.nickname, s.signInscription, s.messageToCreator, s.createdAt)
            from SignRequest s join s.creator creator
            where s.fan.id = :fanId
            order by s.createdAt desc, s.id desc
            """, countQuery = """
            select count(s) from SignRequest s where s.fan.id = :fanId
            """)
    Page<SentRequestPage.Item> findSentRequestHistory(Long fanId, Pageable pageable);

    @Modifying
    @Query(value = """
                insert into SignRequest
                    (fan, creator, nickname, signInscription, messageToCreator, requestAt, status, createdAt)
                values
                    (:fan, :creator, :nickname, :signInscription, :messageToCreator, :requestAt, :status , instant)
                on conflict (fan, creator, requestAt) do nothing
            """)
    int insertIfAbsent(Member fan, Member creator, String nickname,
                       String signInscription, String messageToCreator, LocalDate requestAt,
                       Status status);
}
