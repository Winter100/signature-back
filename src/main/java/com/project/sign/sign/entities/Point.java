package com.project.sign.sign.entities;

public record Point(
        double x,
        double y,
        String color,
        double width,
        long timestamp
) {
}
