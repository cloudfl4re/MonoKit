package dev.cloudfl4re.monokit.client.model;

import java.util.Map;

public record PixelModel(float[] pivot, float neutralTilt, float[][] emitters, Map<String, Part> parts) {
    static final int VERTEX_STRIDE = 8;
    public record Part(float[] body, float[] lens, float[] emission) {}
}
