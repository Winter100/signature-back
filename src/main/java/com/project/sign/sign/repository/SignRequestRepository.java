package com.project.sign.sign.repository;

import com.project.sign.sign.dtos.SignatureRequestResponseDto;
import com.project.sign.sign.entities.SignRequest;
import com.project.sign.sign.entities.Status;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface SignRequestRepository extends JpaRepository<SignRequest, Long> {

    List<SignRequest> findAllByCreatorIdAndStatus(Long creatorId, Status status);


    @Query(value = """
            select new com.project.sign.sign.dtos.SignatureRequestResponseDto(
            s.id,
            fan.id, fan.nickname, fan.profileImage,
            creator.id, creator.nickname, creator.profileImage,
            s.nickname, s.cheerLetter, s.fanLetter,
            s.status, s.createdAt
            )
            from SignRequest s
            join s.fan fan
            join s.creator creator
            where fan.id = :fanId
            order by s.createdAt asc, s.id desc
            """)
    List<SignatureRequestResponseDto> findAllByRequestList(Long fanId);
}
