package dev.cloudfl4re.monokit.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;

final class BeamMeshCache {
    static final VertexFormat.Mode MODE = VertexFormat.Mode.QUADS;
    static final VertexFormat FORMAT = DefaultVertexFormat.POSITION;

    private static final int[] SEGMENTS = {16, 24, 32};
    private static final float[] SLICES = {0.0f, 0.05f, 0.12f, 0.22f, 0.36f, 0.54f, 0.72f, 0.88f, 1.0f};
    private static final VertexBuffer[] BUFFERS = new VertexBuffer[SEGMENTS.length];

    private BeamMeshCache() {}

    static VertexBuffer get(int tier) {
        VertexBuffer buffer = BUFFERS[tier];
        if (buffer != null) return buffer;

        buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            var vertices = Tesselator.getInstance().begin(MODE, FORMAT);
            int segments = SEGMENTS[tier];
            for (int segment = 0; segment < segments; segment++) {
                double angle = segment * (2.0 * Math.PI / segments);
                double next = ((segment + 1) % segments) * (2.0 * Math.PI / segments);
                float x = (float) Math.cos(angle), y = (float) Math.sin(angle);
                float nextX = (float) Math.cos(next), nextY = (float) Math.sin(next);
                for (int slice = 0; slice < SLICES.length - 1; slice++) {
                    float near = SLICES[slice], far = SLICES[slice + 1];
                    vertices.addVertex(x, y, near);
                    vertices.addVertex(x, y, far);
                    vertices.addVertex(nextX, nextY, far);
                    vertices.addVertex(nextX, nextY, near);
                }
            }
            buffer.bind();
            buffer.upload(vertices.buildOrThrow());
        } catch (RuntimeException | Error failure) {
            buffer.close();
            throw failure;
        } finally {
            VertexBuffer.unbind();
        }
        BUFFERS[tier] = buffer;
        return buffer;
    }

    static void clear() {
        for (int tier = 0; tier < BUFFERS.length; tier++) {
            VertexBuffer buffer = BUFFERS[tier];
            if (buffer != null) {
                buffer.close();
                BUFFERS[tier] = null;
            }
        }
    }
}
