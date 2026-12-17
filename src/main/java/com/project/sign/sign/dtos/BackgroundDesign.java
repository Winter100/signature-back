package com.project.sign.sign.dtos;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record BackgroundDesign(
        @NotNull @Min(1) @Max(1) Integer version,
        @NotNull @Valid Fill fill,
        @NotNull @Size(max = 20) List<@NotNull @Valid Decoration> decorations
) {
    private static final String COLOR = "^#[0-9a-fA-F]{6}$";

    public enum FillType { SOLID, LINEAR, RADIAL }
    public enum Shape { CIRCLE, ARC, LINE, STAR, HEART }

    public record Fill(
            @NotNull FillType type,
            @NotNull @Pattern(regexp = COLOR) String color1,
            @NotNull @Pattern(regexp = COLOR) String color2,
            @NotNull @Min(0) @Max(359) Integer angle,
            @NotNull @Min(0) @Max(100) Integer centerX,
            @NotNull @Min(0) @Max(100) Integer centerY
    ) {}

    public record Decoration(
            @NotNull Shape shape,
            @NotNull @Pattern(regexp = COLOR) String color,
            @NotNull @Min(0) @Max(100) Integer x,
            @NotNull @Min(0) @Max(100) Integer y,
            @NotNull @Min(5) @Max(150) Integer size,
            @NotNull @Min(0) @Max(359) Integer rotation,
            @NotNull @Min(0) @Max(100) Integer opacity
    ) {}
}
