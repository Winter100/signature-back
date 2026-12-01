package com.project.sign.sign.entities;

public enum Status {
    PENDING("대기"),
    RESOLVE("완료"),
    REJECT("거부");

    private final String description;

    Status(String description){
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
