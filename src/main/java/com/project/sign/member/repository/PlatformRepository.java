package com.project.sign.member.repository;

import com.project.sign.member.entities.Platform;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PlatformRepository extends JpaRepository<Platform, Long> {
    List<Platform> findAllByOrderBySortOrderAscIdAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select platform from Platform platform order by platform.id")
    List<Platform> findAllForUpdate();

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select platform from Platform platform where platform.id in :ids order by platform.id")
    List<Platform> findSelectedForRead(@Param("ids") List<Long> ids);
}
