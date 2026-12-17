package com.project.sign.sign.repository;

import com.project.sign.sign.entities.SignatureBackground;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SignatureBackgroundRepository extends JpaRepository<SignatureBackground, Long> {
    List<SignatureBackground> findAllByOwnerIdOrderByUpdatedAtDescIdDesc(Long ownerId);
    Optional<SignatureBackground> findByIdAndOwnerId(Long id, Long ownerId);
}
