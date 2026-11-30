package com.project.sign.member.entities;

public enum Role {
    ADMIN("관리자"),
    USER("유저"),
    CREATOR("크리에이터");

    private final String description;

    Role(String description){
        this.description = description;
    }

    public String getDescription(){
        return this.description;
    }
}
