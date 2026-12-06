package dev.cloudfl4re.monokit.console;

import arc.Core;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.input.KeyCode;
import arc.scene.Element;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.style.BaseDrawable;
import arc.scene.ui.Image;
import arc.scene.ui.Label;
import arc.scene.ui.Slider;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.WidgetGroup;
import arc.util.Align;
import com.github.squi2rel.arc.backend.minecraft.MinecraftBatch;
import com.github.squi2rel.arc.backend.minecraft.MinecraftFont;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;

public final class ConsoleDrawables {
    private static final int CORNER_STEPS = 4;
    private static final float[] ARC_COS = new float[CORNER_STEPS + 1];
    private static final float[] ARC_SIN = new float[CORNER_STEPS + 1];
    private static final int PANEL_BG_RGB = 0x151517;

    private static final QuadCollector COLLECTOR = new QuadCollector();
    private static final Matrix4f BATCH_MAT = new Matrix4f();
    private static final Matrix4f TEXT_MAT = new Matrix4f();
    private static final Color TMP_TEXT_COLOR = new Color();

    static {
        for (int i = 0; i <= CORNER_STEPS; i++) {
            double a = i * (Math.PI * 0.5 / CORNER_STEPS);
            ARC_COS[i] = (float) Math.cos(a);
            ARC_SIN[i] = (float) Math.sin(a);
        }
    }

    private ConsoleDrawables() {}

    public static Box box(int bgRgb, int borderRgb, float borderWidth, float radius) {
        return new Box(bgRgb, borderRgb, borderWidth, radius, 1f, 0f, false);
    }

    public static Box box(int bgRgb, int borderRgb, float borderWidth) {
        return new Box(bgRgb, borderRgb, borderWidth, 0f, 1f, 0f, false);
    }

    public static Box solid(int bgRgb, float radius) {
        return new Box(bgRgb, 0, 0f, radius, 1f, 0f, false);
    }

    public static Box solid(int bgRgb) {
        return new Box(bgRgb, 0, 0f, 0f, 1f, 0f, false);
    }

    public static Box track(int bgRgb, float trackHeight) {
        Box b = new Box(bgRgb, 0, 0f, trackHeight * 0.5f, 1f, trackHeight, false);
        b.setMinHeight(trackHeight);
        return b;
    }

    public static Box knob(int bgRgb, int borderRgb, float size) {
        Box b = new Box(bgRgb, borderRgb, 1f, size * 0.5f, 1f, 0f, false);
        b.setMinWidth(size);
        b.setMinHeight(size);
        return b;
    }

    public static SvWheel svWheel() {
        return new SvWheel();
    }

    public static HueStrip hueStrip() {
        return new HueStrip();
    }

    public static BatchGroup batchGroup() {
        return new BatchGroup(-1f, -1f);
    }

    public static BatchGroup sizedBatchGroup(float prefW, float prefH) {
        return new BatchGroup(prefW, prefH);
    }

    public static ActionButton actionButton(
            String title, TextButton.TextButtonStyle baseStyle,
            int bg, int activeBg, int border, int activeBorder, int hoverBorder,
            int textRgb, int activeTextRgb, int disabledTextRgb,
            float borderWidth, float radius, boolean highlight, boolean primary,
            float fontScale, int align, boolean checkmark) {
        return new ActionButton(title, baseStyle, bg, activeBg, border, activeBorder, hoverBorder,
                textRgb, activeTextRgb, disabledTextRgb, borderWidth, radius, highlight, primary,
                fontScale, align, checkmark ? 1 : 0);
    }

    public static ActionButton lockButton(
            TextButton.TextButtonStyle baseStyle,
            int bg, int activeBg, int border, int activeBorder, int hoverBorder,
            int textRgb, int activeTextRgb, int disabledTextRgb,
            float borderWidth, float radius, boolean highlight) {
        return new ActionButton("", baseStyle, bg, activeBg, border, activeBorder, hoverBorder,
                textRgb, activeTextRgb, disabledTextRgb, borderWidth, radius, highlight, false,
                0.84f, 0, 2);
    }

    public static InputListener rootInputListener(Element root, Runnable onToggle) {
        return new InputListener() {
            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                return !event.handled;
            }

            @Override
            public boolean mouseMoved(InputEvent event, float x, float y) {
                return true;
            }

            @Override
            public boolean scrolled(InputEvent event, float x, float y, float amountX, float amountY) {
                return true;
            }

            @Override
            public boolean keyDown(InputEvent event, KeyCode key) {
                var scene = root.getScene();
                Element focus = scene != null ? scene.getKeyboardFocus() : null;
                if (key == KeyCode.escape || (key == KeyCode.g && !(focus instanceof TextField))) {
                    onToggle.run();
                    return true;
                }
                return false;
            }
        };
    }

    private static int shiftRgb(int rgb, int delta) {
        int r = Math.clamp(((rgb >> 16) & 255) + delta, 0, 255);
        int g = Math.clamp(((rgb >> 8) & 255) + delta, 0, 255);
        int b = Math.clamp((rgb & 255) + delta, 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static int blendRgb(int fgRgb, int bgRgb, float alpha) {
        float inv = 1f - alpha;
        int r = Math.clamp(Math.round(((fgRgb >> 16) & 255) * alpha + ((bgRgb >> 16) & 255) * inv), 0, 255);
        int g = Math.clamp(Math.round(((fgRgb >> 8) & 255) * alpha + ((bgRgb >> 8) & 255) * inv), 0, 255);
        int b = Math.clamp(Math.round((fgRgb & 255) * alpha + (bgRgb & 255) * inv), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static Color rgbColor(int rgb) {
        return new Color(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, 1f);
    }

    private static final class QuadCollector {
        private float[] buf = new float[16384];
        private int count;
        private int depth;
        private float u, v, mix;

        void begin() {
            if (depth++ == 0) {
                var white = Core.atlas.white();
                u = white.u;
                v = white.v;
                mix = Draw.getMixColorPacked();
                count = 0;
            }
        }

        void endAndFlush() {
            if (--depth > 0) return;
            depth = 0;
            if (count > 0) {
                Draw.vert(Core.atlas.white().texture, buf, 0, count);
                count = 0;
            }
        }

        private void ensure(int extra) {
            int req = count + extra;
            if (req > buf.length) {
                buf = Arrays.copyOf(buf, Math.max(buf.length << 1, req));
            }
        }

        void rect(float x, float y, float w, float h, float color) {
            float x2 = x + w, y2 = y + h;
            quad(x, y, color, x, y2, color, x2, y2, color, x2, y, color);
        }

        void quad(float x0, float y0, float x1, float y1, float x2, float y2, float x3, float y3, float color) {
            quad(x0, y0, color, x1, y1, color, x2, y2, color, x3, y3, color);
        }

        void quad(float x0, float y0, float c0, float x1, float y1, float c1,
                  float x2, float y2, float c2, float x3, float y3, float c3) {
            ensure(24);
            float[] b = buf;
            int i = count;
            float tu = u, tv = v, m = mix;
            b[i] = x0;     b[i + 1] = y0;  b[i + 2] = c0;  b[i + 3] = tu; b[i + 4] = tv; b[i + 5] = m;
            b[i + 6] = x1; b[i + 7] = y1;  b[i + 8] = c1;  b[i + 9] = tu; b[i + 10] = tv; b[i + 11] = m;
            b[i + 12] = x2; b[i + 13] = y2; b[i + 14] = c2; b[i + 15] = tu; b[i + 16] = tv; b[i + 17] = m;
            b[i + 18] = x3; b[i + 19] = y3; b[i + 20] = c3; b[i + 21] = tu; b[i + 22] = tv; b[i + 23] = m;
            count = i + 24;
        }

        void circle(float cx, float cy, int sides, float radius, float color) {
            float step = (float) (Math.PI * 2.0 / sides);
            for (int i = 0; i < sides; i += 2) {
                float a0 = i * step;
                float a1 = (i + 1) * step;
                float a2 = (i + 2 <= sides ? i + 2 : 0) * step;
                quad(
                        cx, cy,
                        cx + (float) Math.cos(a0) * radius, cy + (float) Math.sin(a0) * radius,
                        cx + (float) Math.cos(a1) * radius, cy + (float) Math.sin(a1) * radius,
                        cx + (float) Math.cos(a2) * radius, cy + (float) Math.sin(a2) * radius,
                        color);
            }
        }
    }

    public static final class Box extends BaseDrawable {
        private float bgR, bgG, bgB;
        private float bdR, bdG, bdB;
        private float borderWidth;
        private float radius;
        private float alpha;
        private float trackHeight;
        private boolean topHighlight;

        Box(int bgRgb, int borderRgb, float borderWidth, float radius, float alpha, float trackHeight, boolean topHighlight) {
            setColors(bgRgb, borderRgb, alpha);
            this.borderWidth = borderWidth;
            this.radius = Math.max(0f, radius);
            this.trackHeight = trackHeight;
            this.topHighlight = topHighlight;
        }

        public Box setColors(int bgRgb, int borderRgb, float alpha) {
            this.bgR = ((bgRgb >> 16) & 255) / 255f;
            this.bgG = ((bgRgb >> 8) & 255) / 255f;
            this.bgB = (bgRgb & 255) / 255f;
            this.bdR = ((borderRgb >> 16) & 255) / 255f;
            this.bdG = ((borderRgb >> 8) & 255) / 255f;
            this.bdB = (borderRgb & 255) / 255f;
            this.alpha = alpha;
            return this;
        }

        public Box setBg(int bgRgb) {
            this.bgR = ((bgRgb >> 16) & 255) / 255f;
            this.bgG = ((bgRgb >> 8) & 255) / 255f;
            this.bgB = (bgRgb & 255) / 255f;
            return this;
        }

        public Box setBorderWidth(float width) {
            this.borderWidth = width;
            return this;
        }

        public Box setRadius(float radius) {
            this.radius = Math.max(0f, radius);
            return this;
        }

        public Box highlight(boolean on) {
            this.topHighlight = on;
            return this;
        }

        public Box padX(float left, float right) {
            setLeftWidth(left);
            setRightWidth(right);
            return this;
        }

        public Box minSize(float width, float height) {
            setMinWidth(width);
            setMinHeight(height);
            return this;
        }

        @Override
        public void draw(float x, float y, float w, float h) {
            float prevAlpha = Draw.getColorAlpha();
            float a = alpha * prevAlpha;
            if (a <= 0.001f || w <= 0f || h <= 0f) return;
            COLLECTOR.begin();
            try {
                if (trackHeight > 0f) {
                    float ty = y + (h - trackHeight) * 0.5f;
                    float tr = Math.min(radius, Math.min(w, trackHeight) * 0.5f);
                    fillRounded(x, ty, w, trackHeight, tr, Color.toFloatBits(bgR, bgG, bgB, a));
                    return;
                }
                float r = Math.min(radius, Math.min(w, h) * 0.5f);
                float bw = borderWidth > 0f ? Math.min(borderWidth, Math.min(w, h) * 0.5f) : 0f;
                float iw = w - bw * 2f;
                float ih = h - bw * 2f;
                float ir = Math.max(0f, r - bw);

                if (a >= 0.999f) {
                    if (bw > 0f) {
                        fillRounded(x, y, w, h, r, Color.toFloatBits(bdR, bdG, bdB, 1f));
                    }
                    if (iw > 0f && ih > 0f) {
                        fillRounded(x + bw, y + bw, iw, ih, ir, Color.toFloatBits(bgR, bgG, bgB, 1f));
                        if (topHighlight && iw > ir * 2f + 2f && ih >= 4f) {
                            COLLECTOR.rect(x + bw + ir, y + h - bw - 1f, iw - ir * 2f, 1f, Color.toFloatBits(1f, 1f, 1f, 0.08f));
                        }
                    }
                } else {
                    if (iw > 0f && ih > 0f) {
                        fillRounded(x + bw, y + bw, iw, ih, ir, Color.toFloatBits(bgR, bgG, bgB, a));
                        if (topHighlight && iw > ir * 2f + 2f && ih >= 4f) {
                            COLLECTOR.rect(x + bw + ir, y + h - bw - 1f, iw - ir * 2f, 1f, Color.toFloatBits(1f, 1f, 1f, 0.08f * a));
                        }
                    }
                    if (bw > 0f) {
                        strokeRounded(x, y, w, h, r, bw, Color.toFloatBits(bdR, bdG, bdB, a));
                    }
                }
            } finally {
                COLLECTOR.endAndFlush();
            }
        }

        private static void fillRounded(float x, float y, float w, float h, float r, float color) {
            if (r <= 0.5f) {
                COLLECTOR.rect(x, y, w, h, color);
                return;
            }
            float midW = w - r * 2f;
            float midH = h - r * 2f;
            if (midW > 0f) COLLECTOR.rect(x + r, y, midW, h, color);
            if (midH > 0f) {
                COLLECTOR.rect(x, y + r, r, midH, color);
                COLLECTOR.rect(x + w - r, y + r, r, midH, color);
            }
            boolean coarse = r <= 5f;
            fillCorner(x + w - r, y + h - r, r, 1f, 1f, coarse, color);
            fillCorner(x + r, y + h - r, r, -1f, 1f, coarse, color);
            fillCorner(x + r, y + r, r, -1f, -1f, coarse, color);
            fillCorner(x + w - r, y + r, r, 1f, -1f, coarse, color);
        }

        private static void fillCorner(float cx, float cy, float r, float sx, float sy, boolean coarse, float color) {
            if (coarse) {
                float x0 = cx + sx * r, y0 = cy;
                float x2 = cx + sx * r * ARC_COS[2], y2 = cy + sy * r * ARC_SIN[2];
                float x4 = cx, y4 = cy + sy * r;
                COLLECTOR.quad(cx, cy, x0, y0, x2, y2, x4, y4, color);
                return;
            }
            float x0 = cx + sx * r, y0 = cy;
            float x1 = cx + sx * r * ARC_COS[1], y1 = cy + sy * r * ARC_SIN[1];
            float x2 = cx + sx * r * ARC_COS[2], y2 = cy + sy * r * ARC_SIN[2];
            float x3 = cx + sx * r * ARC_COS[3], y3 = cy + sy * r * ARC_SIN[3];
            float x4 = cx, y4 = cy + sy * r;
            COLLECTOR.quad(cx, cy, x0, y0, x1, y1, x2, y2, color);
            COLLECTOR.quad(cx, cy, x2, y2, x3, y3, x4, y4, color);
        }

        private static void strokeRounded(float x, float y, float w, float h, float r, float bw, float color) {
            if (r <= 0.5f) {
                COLLECTOR.rect(x, y, w, bw, color);
                COLLECTOR.rect(x, y + h - bw, w, bw, color);
                float innerH = h - bw * 2f;
                if (innerH > 0f) {
                    COLLECTOR.rect(x, y + bw, bw, innerH, color);
                    COLLECTOR.rect(x + w - bw, y + bw, bw, innerH, color);
                }
                return;
            }
            float straightW = w - r * 2f;
            float straightH = h - r * 2f;
            if (straightW > 0f) {
                COLLECTOR.rect(x + r, y, straightW, bw, color);
                COLLECTOR.rect(x + r, y + h - bw, straightW, bw, color);
            }
            if (straightH > 0f) {
                COLLECTOR.rect(x, y + r, bw, straightH, color);
                COLLECTOR.rect(x + w - bw, y + r, bw, straightH, color);
            }
            float ri = Math.max(0f, r - bw);
            int step = r <= 5f ? 2 : 1;
            strokeCorner(x + w - r, y + h - r, r, ri, 1f, 1f, step, color);
            strokeCorner(x + r, y + h - r, r, ri, -1f, 1f, step, color);
            strokeCorner(x + r, y + r, r, ri, -1f, -1f, step, color);
            strokeCorner(x + w - r, y + r, r, ri, 1f, -1f, step, color);
        }

        private static void strokeCorner(float cx, float cy, float ro, float ri, float sx, float sy, int step, float color) {
            for (int i = 0; i < CORNER_STEPS; i += step) {
                int j = Math.min(CORNER_STEPS, i + step);
                float c0 = ARC_COS[i], s0 = ARC_SIN[i];
                float c1 = ARC_COS[j], s1 = ARC_SIN[j];
                COLLECTOR.quad(
                        cx + sx * ro * c0, cy + sy * ro * s0,
                        cx + sx * ro * c1, cy + sy * ro * s1,
                        cx + sx * ri * c1, cy + sy * ri * s1,
                        cx + sx * ri * c0, cy + sy * ri * s0,
                        color);
            }
        }
    }

    public static final class SvWheel extends BaseDrawable {
        private static final int GRID = 6;
        private float s = 0f, v = 1f;
        private float hr = 1f, hg = 0f, hb = 0f;
        private float curR = 1f, curG = 1f, curB = 1f;
        private final float[] gridColors = new float[(GRID + 1) * (GRID + 1)];
        private float cachedAlpha = -1f;
        private boolean dirty = true;

        public void setHsv(float h01, float s, float v) {
            float nh = ((h01 % 1f) + 1f) % 1f;
            float ns = Math.clamp(s, 0f, 1f);
            float nv = Math.clamp(v, 0f, 1f);
            this.s = ns;
            this.v = nv;
            float h6 = nh * 6f;
            int sector = (int) h6;
            float f = h6 - sector;
            float r, g, b;
            switch (sector % 6) {
                case 0 -> { r = 1f; g = f; b = 0f; }
                case 1 -> { r = 1f - f; g = 1f; b = 0f; }
                case 2 -> { r = 0f; g = 1f; b = f; }
                case 3 -> { r = 0f; g = 1f - f; b = 1f; }
                case 4 -> { r = f; g = 0f; b = 1f; }
                default -> { r = 1f; g = 0f; b = 1f - f; }
            }
            if (r != hr || g != hg || b != hb) {
                hr = r; hg = g; hb = b;
                dirty = true;
            }
            curR = nv * (1f + (hr - 1f) * ns);
            curG = nv * (1f + (hg - 1f) * ns);
            curB = nv * (1f + (hb - 1f) * ns);
        }

        private void rebuildColors(float alpha) {
            if (!dirty && Math.abs(alpha - cachedAlpha) < 0.002f) return;
            cachedAlpha = alpha;
            dirty = false;
            int stride = GRID + 1;
            for (int iy = 0; iy <= GRID; iy++) {
                float vv = iy / (float) GRID;
                int row = iy * stride;
                for (int ix = 0; ix <= GRID; ix++) {
                    float su = ix / (float) GRID;
                    float r = vv * (1f + (hr - 1f) * su);
                    float g = vv * (1f + (hg - 1f) * su);
                    float b = vv * (1f + (hb - 1f) * su);
                    gridColors[row + ix] = Color.toFloatBits(r, g, b, alpha);
                }
            }
        }

        @Override
        public void draw(float x, float y, float w, float h) {
            float a = Draw.getColorAlpha();
            if (a <= 0.001f || w <= 0f || h <= 0f) return;
            rebuildColors(a);
            COLLECTOR.begin();
            try {
                int stride = GRID + 1;
                float cellW = w / GRID;
                float cellH = h / GRID;
                for (int iy = 0; iy < GRID; iy++) {
                    float y0 = y + iy * cellH;
                    float y1 = y0 + cellH;
                    int row0 = iy * stride;
                    int row1 = row0 + stride;
                    for (int ix = 0; ix < GRID; ix++) {
                        float x0 = x + ix * cellW;
                        float x1 = x0 + cellW;
                        COLLECTOR.quad(
                                x0, y0, gridColors[row0 + ix],
                                x0, y1, gridColors[row1 + ix],
                                x1, y1, gridColors[row1 + ix + 1],
                                x1, y0, gridColors[row0 + ix + 1]);
                    }
                }
                float cx = x + s * w;
                float cy = y + v * h;
                COLLECTOR.circle(cx, cy, 12, 6.4f, Color.toFloatBits(1f, 1f, 1f, a));
                COLLECTOR.circle(cx, cy, 12, 4.4f, Color.toFloatBits(0f, 0f, 0f, a));
                COLLECTOR.circle(cx, cy, 10, 2.8f, Color.toFloatBits(curR, curG, curB, a));
            } finally {
                COLLECTOR.endAndFlush();
            }
        }
    }

    public static final class HueStrip extends BaseDrawable {
        private static final float[][] STOPS = {
                {1f, 0f, 0f}, {1f, 1f, 0f}, {0f, 1f, 0f},
                {0f, 1f, 1f}, {0f, 0f, 1f}, {1f, 0f, 1f}, {1f, 0f, 0f}
        };
        private float h01 = 0f;
        private final float[] packed = new float[7];
        private float cachedAlpha = -1f;

        public void setHue(float h01) {
            this.h01 = ((h01 % 1f) + 1f) % 1f;
        }

        @Override
        public void draw(float x, float y, float w, float h) {
            float a = Draw.getColorAlpha();
            if (a <= 0.001f || w <= 0f || h <= 0f) return;
            if (Math.abs(a - cachedAlpha) >= 0.002f) {
                cachedAlpha = a;
                for (int i = 0; i < 7; i++) {
                    packed[i] = Color.toFloatBits(STOPS[i][0], STOPS[i][1], STOPS[i][2], a);
                }
            }
            COLLECTOR.begin();
            try {
                float segW = w / 6f;
                for (int i = 0; i < 6; i++) {
                    float x0 = x + i * segW;
                    float x1 = x0 + segW;
                    COLLECTOR.quad(x0, y, packed[i], x0, y + h, packed[i], x1, y + h, packed[i + 1], x1, y, packed[i + 1]);
                }
                float cx = Math.clamp(x + h01 * w, x + 3f, x + w - 3f);
                COLLECTOR.rect(cx - 3f, y, 6f, h, Color.toFloatBits(1f, 1f, 1f, a));
                COLLECTOR.rect(cx - 1.5f, y, 3f, h, Color.toFloatBits(0f, 0f, 0f, a));
            } finally {
                COLLECTOR.endAndFlush();
            }
        }
    }

    public static final class ActionButton extends TextButton {
        private final Box box;
        private final int bg, overBg, downBg, activeBg, activeOverBg, activeDownBg;
        private final int disabledBg, disabledActiveBg;
        private final int border, hoverBorder, activeBorder, disabledBorder;
        private final Color normalInk, activeInk, disabledInk;
        private final int iconMode;
        private int lastFillRgb;
        private boolean active;

        ActionButton(String title, TextButtonStyle baseStyle,
                     int bg, int activeBg, int border, int activeBorder, int hoverBorder,
                     int textRgb, int activeTextRgb, int disabledTextRgb,
                     float borderWidth, float radius, boolean highlight, boolean primary,
                     float fontScale, int align, int iconMode) {
            super(iconMode != 0 ? "" : title, makeStyle(baseStyle, bg, border, borderWidth, radius, highlight, textRgb, disabledTextRgb));
            this.box = (Box) getStyle().up;
            this.bg = bg;
            boolean normalLight = primary || bg == 0xf2f2f3;
            this.overBg = shiftRgb(bg, normalLight ? -14 : 14);
            this.downBg = shiftRgb(bg, normalLight ? -26 : -8);
            this.activeBg = activeBg;
            boolean activeLight = primary || activeBg == 0xf2f2f3;
            this.activeOverBg = shiftRgb(activeBg, activeLight ? -14 : 14);
            this.activeDownBg = shiftRgb(activeBg, activeLight ? -26 : -8);
            this.disabledBg = blendRgb(bg, PANEL_BG_RGB, 0.48f);
            this.disabledActiveBg = blendRgb(activeBg, PANEL_BG_RGB, 0.48f);
            this.border = border;
            this.hoverBorder = hoverBorder;
            this.activeBorder = activeBorder;
            this.disabledBorder = blendRgb(border, PANEL_BG_RGB, 0.48f);
            this.normalInk = rgbColor(textRgb);
            this.activeInk = rgbColor(activeTextRgb);
            this.disabledInk = rgbColor(disabledTextRgb);
            this.iconMode = iconMode;
            this.lastFillRgb = bg;
            getLabel().setFontScale(fontScale);
            if (align != 0) getLabel().setAlignment(align);
        }

        private static TextButtonStyle makeStyle(TextButtonStyle base, int bg, int border, float borderWidth,
                                                 float radius, boolean highlight, int textRgb, int disabledTextRgb) {
            TextButtonStyle style = new TextButtonStyle(base);
            Box box = new Box(bg, border, borderWidth, radius, 1f, 0f, highlight && bg != 0xf2f2f3);
            style.up = box;
            style.over = null;
            style.down = null;
            style.checked = null;
            style.checkedOver = null;
            style.disabled = null;
            style.fontColor = rgbColor(textRgb);
            style.overFontColor = null;
            style.downFontColor = null;
            style.checkedFontColor = null;
            style.checkedOverFontColor = null;
            style.disabledFontColor = rgbColor(disabledTextRgb);
            return style;
        }

        public void setActive(boolean value) {
            this.active = value;
        }

        public boolean isActive() {
            return active;
        }

        boolean isIconOnly() {
            return iconMode != 0;
        }

        Color resolvedInk() {
            return !isDisabled() ? (active ? activeInk : normalInk) : disabledInk;
        }

        private Color syncColors() {
            boolean en = !isDisabled();
            if (!en) {
                int disFill = active ? disabledActiveBg : disabledBg;
                lastFillRgb = disFill;
                box.setColors(disFill, disabledBorder, 1f);
                return disabledInk;
            }
            boolean over = isOver();
            boolean down = isPressed();
            int fillRgb;
            if (active) {
                fillRgb = down ? activeDownBg : (over ? activeOverBg : activeBg);
            } else {
                fillRgb = down ? downBg : (over ? overBg : bg);
            }
            lastFillRgb = fillRgb;
            int bdRgb = active ? activeBorder : (over ? hoverBorder : border);
            box.setColors(fillRgb, bdRgb, 1f);
            return active ? activeInk : normalInk;
        }

        void drawBackgroundOnly(float alpha) {
            validate();
            Color ink = syncColors();
            float a = alpha * color.a;
            if (a <= 0.001f) return;
            float saved = Draw.getColorPacked();
            Draw.color(1f, 1f, 1f, a);
            box.draw(x, y, width, height);
            if (iconMode == 1 && active) {
                drawCheckmark(x, y, width, height, Color.toFloatBits(ink.r, ink.g, ink.b, a));
            } else if (iconMode == 2) {
                float bgCol = Color.toFloatBits(
                        ((lastFillRgb >> 16) & 255) / 255f,
                        ((lastFillRgb >> 8) & 255) / 255f,
                        (lastFillRgb & 255) / 255f, a);
                drawPadlock(x, y, width, height, active, Color.toFloatBits(ink.r, ink.g, ink.b, a), bgCol);
            }
            Draw.color(saved);
        }

        void drawLabelOnly(float alpha) {
            if (iconMode != 0) return;
            validate();
            getLabel().getStyle().fontColor = resolvedInk();
            float savedParent = this.parentAlpha;
            this.parentAlpha = alpha;
            drawChildren();
            this.parentAlpha = savedParent;
        }

        @Override
        public void draw() {
            float alpha = this.parentAlpha;
            drawBackgroundOnly(alpha);
            drawLabelOnly(alpha);
        }

        private static void drawCheckmark(float x, float y, float w, float h, float color) {
            COLLECTOR.begin();
            try {
                float x0 = x + w * 0.24f, y0 = y + h * 0.48f;
                float x1 = x + w * 0.43f, y1 = y + h * 0.28f;
                float x2 = x + w * 0.77f, y2 = y + h * 0.69f;
                float t = Math.max(1.15f, w * 0.075f);
                drawStroke(x0, y0, x1, y1, t, color);
                drawStroke(x1 - t * 0.25f, y1, x2, y2, t, color);
            } finally {
                COLLECTOR.endAndFlush();
            }
        }

        private static void drawPadlock(float x, float y, float w, float h, boolean locked, float inkCol, float bgCol) {
            COLLECTOR.begin();
            try {
                float s = Math.min(w, h);
                float cx = x + w * 0.5f;
                float cy = y + h * 0.5f;
                float bw = s * 0.46f;
                float bh = s * 0.34f;
                float bx = cx - bw * 0.5f;
                float by = cy - s * 0.30f;
                float bodyTop = by + bh;

                float t = Math.max(1.8f, s * 0.072f);
                float ro = bw * 0.36f;
                float ri = Math.max(1.0f, ro - t);
                float ay = bodyTop + (locked ? s * 0.09f : s * 0.13f);
                COLLECTOR.rect(cx - ro, bodyTop - 0.6f, t, ay - bodyTop + 0.6f, inkCol);
                float rightBottom = locked ? (bodyTop - 0.6f) : (bodyTop + s * 0.075f);
                if (ay > rightBottom) {
                    COLLECTOR.rect(cx + ri, rightBottom, t, ay - rightBottom, inkCol);
                }
                int segs = 6;
                for (int i = 0; i < segs; i++) {
                    double a0 = Math.PI * i / segs;
                    double a1 = Math.PI * (i + 1) / segs;
                    float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
                    float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
                    COLLECTOR.quad(
                            cx + ro * c0, ay + ro * s0,
                            cx + ro * c1, ay + ro * s1,
                            cx + ri * c1, ay + ri * s1,
                            cx + ri * c0, ay + ri * s0,
                            inkCol);
                }

                Box.fillRounded(bx, by, bw, bh, Math.min(2.2f, s * 0.07f), inkCol);
                float khR = Math.max(1.1f, s * 0.052f);
                float khY = by + bh * 0.58f;
                COLLECTOR.circle(cx, khY, 8, khR, bgCol);
                COLLECTOR.rect(cx - khR * 0.52f, by + bh * 0.22f, khR * 1.04f, bh * 0.34f, bgCol);
            } finally {
                COLLECTOR.endAndFlush();
            }
        }

        private static void drawStroke(float ax, float ay, float bx, float by, float halfWidth, float color) {
            float dx = bx - ax, dy = by - ay;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 1e-4f) return;
            float nx = (-dy / len) * halfWidth;
            float ny = (dx / len) * halfWidth;
            COLLECTOR.quad(ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny, ax - nx, ay - ny, color);
        }
    }

    public static final class BatchGroup extends WidgetGroup {
        private final float prefW, prefH;
        private final Matrix4f screenMat = new Matrix4f();
        private boolean resetAlphaNext;

        BatchGroup(float prefW, float prefH) {
            this.prefW = prefW;
            this.prefH = prefH;
        }

        @Override
        public float getPrefWidth() {
            return prefW >= 0f ? prefW : super.getPrefWidth();
        }

        @Override
        public float getPrefHeight() {
            return prefH >= 0f ? prefH : super.getPrefHeight();
        }

        @Override
        protected void drawChildren() {
            float alpha = this.parentAlpha * this.color.a;
            if (alpha <= 0.001f) return;
            if (alpha < 0.999f) {
                resetAlphaNext = true;
                super.drawChildren();
                return;
            }
            if (resetAlphaNext) {
                resetAlphaNext = false;
                super.drawChildren();
                return;
            }
            float savedParent = this.parentAlpha;
            this.parentAlpha = 1f;
            boolean screenTextBatch = Core.batch instanceof MinecraftBatch;
            try {
                if (transform) {
                    applyTransform(computeTransform());
                    try {
                        drawBothPasses(0f, 0f, screenTextBatch);
                    } finally {
                        resetTransform();
                    }
                } else {
                    drawBothPasses(x, y, screenTextBatch);
                }
            } finally {
                this.parentAlpha = savedParent;
            }
        }

        private void drawBothPasses(float offsetX, float offsetY, boolean screenTextBatch) {
            COLLECTOR.begin();
            try {
                drawShapesPass(offsetX, offsetY);
            } finally {
                COLLECTOR.endAndFlush();
            }

            if (screenTextBatch) {
                Draw.flush();
                var mc = Minecraft.getInstance();
                var mcFont = mc.font;
                var buf = mc.renderBuffers().bufferSource();
                float guiH = mc.getWindow().getGuiScaledHeight();
                float[] m = Draw.trans().val;
                BATCH_MAT.set(
                        m[0], m[1], 0f, 0f,
                        m[3], m[4], 0f, 0f,
                        0f,   0f,   1f, 0f,
                        m[6], m[7], 0f, 1f);
                screenMat.identity().translate(0f, guiH, 0f).scale(0.5f, -0.5f, 1f).mul(BATCH_MAT);
                float fontScale = MinecraftFont.scaled();
                boolean[] textDirty = { false };
                try {
                    drawTextAndOverlayPassScreen(offsetX, offsetY, screenMat, mcFont, buf, fontScale, textDirty);
                } finally {
                    if (textDirty[0]) buf.endBatch();
                }
            } else {
                drawTextAndOverlayPassArc(offsetX, offsetY);
            }
        }

        private void drawShapesPass(float offsetX, float offsetY) {
            var snap = children;
            Element[] items = snap.begin();
            int size = snap.size;
            var cull = cullingArea;
            float cullLeft = 0f, cullRight = 0f, cullBottom = 0f, cullTop = 0f;
            if (cull != null) {
                cullLeft = cull.x;
                cullRight = cullLeft + cull.width;
                cullBottom = cull.y;
                cullTop = cullBottom + cull.height;
            }
            try {
                for (int i = 0; i < size; i++) {
                    Element child = items[i];
                    if (!child.visible) continue;
                    float cx = child.x + child.translation.x;
                    float cy = child.y + child.translation.y;
                    if (cull != null && child.cullable) {
                        if (cx > cullRight || cx + child.getWidth() < cullLeft
                                || cy > cullTop || cy + child.getHeight() < cullBottom) {
                            continue;
                        }
                    }
                    if (child instanceof BatchGroup sub && !sub.transform) {
                        if (sub.color.a > 0.001f) {
                            sub.drawShapesPass(offsetX + cx, offsetY + cy);
                        }
                        continue;
                    }
                    if (child instanceof ActionButton btn) {
                        float ox = btn.x, oy = btn.y;
                        btn.x = cx + offsetX;
                        btn.y = cy + offsetY;
                        try {
                            btn.drawBackgroundOnly(1f);
                        } finally {
                            btn.x = ox;
                            btn.y = oy;
                        }
                        continue;
                    }
                    if (child instanceof Image || child instanceof Slider) {
                        float ox = child.x, oy = child.y;
                        child.x = cx + offsetX;
                        child.y = cy + offsetY;
                        try {
                            child.draw();
                        } finally {
                            child.x = ox;
                            child.y = oy;
                        }
                    }
                }
            } finally {
                snap.end();
            }
        }

        private void drawTextAndOverlayPassArc(float offsetX, float offsetY) {
            var snap = children;
            Element[] items = snap.begin();
            int size = snap.size;
            var cull = cullingArea;
            float cullLeft = 0f, cullRight = 0f, cullBottom = 0f, cullTop = 0f;
            if (cull != null) {
                cullLeft = cull.x;
                cullRight = cullLeft + cull.width;
                cullBottom = cull.y;
                cullTop = cullBottom + cull.height;
            }
            try {
                for (int i = 0; i < size; i++) {
                    Element child = items[i];
                    if (!child.visible) continue;
                    float cx = child.x + child.translation.x;
                    float cy = child.y + child.translation.y;
                    if (cull != null && child.cullable) {
                        if (cx > cullRight || cx + child.getWidth() < cullLeft
                                || cy > cullTop || cy + child.getHeight() < cullBottom) {
                            continue;
                        }
                    }
                    if (child instanceof BatchGroup sub && !sub.transform) {
                        if (sub.color.a > 0.001f) {
                            sub.drawTextAndOverlayPassArc(offsetX + cx, offsetY + cy);
                        }
                        continue;
                    }
                    if (child instanceof ActionButton btn) {
                        float ox = btn.x, oy = btn.y;
                        btn.x = cx + offsetX;
                        btn.y = cy + offsetY;
                        try {
                            btn.drawLabelOnly(1f);
                        } finally {
                            btn.x = ox;
                            btn.y = oy;
                        }
                        continue;
                    }
                    if (child instanceof Image || child instanceof Slider) continue;
                    float ox = child.x, oy = child.y;
                    child.x = cx + offsetX;
                    child.y = cy + offsetY;
                    try {
                        child.draw();
                    } finally {
                        child.x = ox;
                        child.y = oy;
                    }
                }
            } finally {
                snap.end();
            }
        }

        private void drawTextAndOverlayPassScreen(float offsetX, float offsetY, Matrix4f baseMat, Font mcFont,
                                                  MultiBufferSource.BufferSource buf, float fontScale, boolean[] textDirty) {
            var snap = children;
            Element[] items = snap.begin();
            int size = snap.size;
            var cull = cullingArea;
            float cullLeft = 0f, cullRight = 0f, cullBottom = 0f, cullTop = 0f;
            if (cull != null) {
                cullLeft = cull.x;
                cullRight = cullLeft + cull.width;
                cullBottom = cull.y;
                cullTop = cullBottom + cull.height;
            }
            try {
                for (int i = 0; i < size; i++) {
                    Element child = items[i];
                    if (!child.visible) continue;
                    float cx = child.x + child.translation.x;
                    float cy = child.y + child.translation.y;
                    if (cull != null && child.cullable) {
                        if (cx > cullRight || cx + child.getWidth() < cullLeft
                                || cy > cullTop || cy + child.getHeight() < cullBottom) {
                            continue;
                        }
                    }
                    if (child instanceof BatchGroup sub && !sub.transform) {
                        if (sub.color.a > 0.001f) {
                            sub.drawTextAndOverlayPassScreen(offsetX + cx, offsetY + cy, baseMat, mcFont, buf, fontScale, textDirty);
                        }
                        continue;
                    }
                    if (child instanceof ActionButton btn) {
                        if (!btn.isIconOnly()) {
                            var lab = btn.getLabel();
                            float bx = cx + offsetX, bw = btn.getWidth();
                            if ((lab.getLabelAlign() & Align.left) != 0 && bw > 16f) {
                                bx += 6f;
                                bw -= 10f;
                            }
                            if (drawLabelFast(lab, bx, cy + offsetY, bw, btn.getHeight(),
                                    btn.resolvedInk(), btn.color.a, baseMat, mcFont, buf, fontScale)) {
                                textDirty[0] = true;
                            }
                        }
                        continue;
                    }
                    if (child instanceof Label lab) {
                        var styleCol = lab.getStyle().fontColor;
                        TMP_TEXT_COLOR.set(lab.color);
                        if (styleCol != null) TMP_TEXT_COLOR.mul(styleCol);
                        if (drawLabelFast(lab, cx + offsetX, cy + offsetY, lab.getWidth(), lab.getHeight(),
                                TMP_TEXT_COLOR, 1f, baseMat, mcFont, buf, fontScale)) {
                            textDirty[0] = true;
                        }
                        continue;
                    }
                    if (child instanceof Image || child instanceof Slider) continue;
                    if (textDirty[0]) {
                        buf.endBatch();
                        textDirty[0] = false;
                    }
                    float ox = child.x, oy = child.y;
                    child.x = cx + offsetX;
                    child.y = cy + offsetY;
                    try {
                        child.draw();
                    } finally {
                        child.x = ox;
                        child.y = oy;
                    }
                }
            } finally {
                snap.end();
            }
        }

        private static boolean drawLabelFast(Label lab, float x, float y, float w, float h,
                                             Color ink, float alphaMul, Matrix4f baseMat, Font mcFont,
                                             MultiBufferSource.BufferSource buf, float fontScale) {
            var sb = lab.getText();
            if (sb == null || sb.length() == 0) return false;
            float a = ink.a * alphaMul;
            int ai = Math.clamp(Math.round(a * 255f), 0, 255);
            if (ai < 4) return false;
            int ri = Math.clamp(Math.round(ink.r * 255f), 0, 255);
            int gi = Math.clamp(Math.round(ink.g * 255f), 0, 255);
            int bi = Math.clamp(Math.round(ink.b * 255f), 0, 255);
            int argb = (ai << 24) | (ri << 16) | (gi << 8) | bi;

            float sx = lab.getFontScaleX() * fontScale;
            float sy = lab.getFontScaleY() * fontScale;
            if (sx <= 1e-4f || sy <= 1e-4f) return false;

            String text = sb.toString();
            int rawW = mcFont.width(text);
            float maxRawW = w > 1f ? (w / sx) : Float.MAX_VALUE;
            if (rawW > maxRawW && maxRawW > 4f) {
                int ellW = mcFont.width("...");
                int cut = Math.max(0, (int) (maxRawW - ellW));
                text = mcFont.plainSubstrByWidth(text, cut) + "...";
                rawW = mcFont.width(text);
            }

            float textW = rawW * sx;
            float textH = 9f * sy;
            int align = lab.getLabelAlign();
            float tx;
            if ((align & Align.left) != 0) tx = x;
            else if ((align & Align.right) != 0) tx = x + w - textW;
            else tx = x + (w - textW) * 0.5f;

            float ty;
            if ((align & Align.top) != 0) ty = y + h;
            else if ((align & Align.bottom) != 0) ty = y + textH;
            else ty = y + (h + textH) * 0.5f;

            TEXT_MAT.set(baseMat).translate(tx, ty, 0f).scale(sx, -sy, 1f);
            mcFont.drawInBatch(text, 0f, 0f, argb, false, TEXT_MAT, buf, Font.DisplayMode.SEE_THROUGH, 0, 15728880);
            return true;
        }
    }
}
