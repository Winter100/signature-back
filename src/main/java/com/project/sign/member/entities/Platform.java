package com.project.sign.member.entities;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Platform {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Getter
    private Long id;

    @Column(name = "\"value\"", nullable = false, unique = true)
    @Getter
    private String value;

    @Column(name = "sort_order", nullable = false)
    @Getter
    private int sortOrder;

    @Column(name = "image_key", unique = true)
    @Getter
    private UUID imageKey;

    public Platform(String value, int sortOrder) {
        this.value = value;
        this.sortOrder = sortOrder;
    }

    public void rename(String value) {
        this.value = value;
    }

    public void moveTo(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public void changeImage(UUID imageKey) {
        this.imageKey = imageKey;
    }
}
