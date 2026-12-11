package dev.cloudfl4re.monokit.console;

import static dev.cloudfl4re.monokit.console.ConsoleJson.*;
import static dev.cloudfl4re.monokit.console.ConsoleWidgets.*;

import arc.input.KeyCode;
import arc.scene.Group;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.ui.Image;
import arc.scene.ui.TextField;
import com.github.squi2rel.arc.runtime.ArcClientRuntime;
import java.awt.Color;
import java.util.HexFormat;

final class ConsoleColorPicker {
    private final ConsoleView view;
    private final ConsoleWidgets ui;
    private final Group body;
    private final int x, y, width, height;
    private final ConsoleDrawables.SvWheel square = ConsoleDrawables.svWheel();
    private final ConsoleDrawables.HueStrip hueStrip = ConsoleDrawables.hueStrip();
    private final ConsoleDrawables.Box swatch = ConsoleDrawables.box(0xffffff, BORDER, 1, 6);
    private final float[] hsv = {0, 0, 1};
    private TextField hex;
    private int color = -1;
    private boolean dragging;

    ConsoleColorPicker(ConsoleView view, ConsoleWidgets ui, Group body, int x, int y, int width, int height) {
        this.view = view;
        this.ui = ui;
        this.body = body;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    void build() {
        int w = width - 20, squareHeight = height - 84;
        Image sv = surface(body, x + 10, y + 74, w, squareHeight, square);
        Image hue = surface(body, x + 10, y + 44, w, 22, hueStrip);
        wire(sv, (px, py) -> { hsv[1] = Math.clamp(px / w, 0, 1); hsv[2] = Math.clamp(py / squareHeight, 0, 1); });
        wire(hue, (px, py) -> hsv[0] = Math.clamp(px / w, 0, .99999f));
        surface(body, x + 10, y + 10, 26, 26, swatch);
        hex = ui.field(body, "#ffffff", "#RRGGBB", x + 44, y + 10, width - 128, 26, 7);
        ui.button(body, "应用", x + width - 70, y + 10, 60, 26, () -> {
            String input = hex.getText().trim().replaceFirst("^#", "");
            if (!input.matches("[0-9A-Fa-f]{6}")) { view.notice("请输入 6 位色号，如 FFFFFF", true); return; }
            int rgb = Integer.parseInt(input, 16);
            setColor(rgb);
            view.patch("fixture.patch", object("color", rgb), true);
        }, NEVER, view::canEdit, false, false);
        ui.bind(() -> {
            var f = view.fixture();
            if (f != null && !dragging) setColor((int) view.actions.pendingValue("fixture.patch", f.id(), "color", num(f.lighting(), "color", 0xffffff)));
        });
    }

    private void setColor(int rgb) {
        rgb &= 0xffffff;
        if (rgb == color) return;
        float lastHue = hsv[0];
        Color.RGBtoHSB((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, hsv);
        if (hsv[1] < .0001f) hsv[0] = lastHue;
        paint(rgb);
    }

    private void paint(int rgb) {
        color = rgb;
        square.setHsv(hsv[0], hsv[1], hsv[2]);
        hueStrip.setHue(hsv[0]);
        swatch.setBg(rgb);
        if (view.scene.getKeyboardFocus() != hex && ArcClientRuntime.scene().getKeyboardFocus() != hex) {
            hex.setText("#" + HexFormat.of().toHexDigits(rgb, 6));
        }
    }

    private void wire(Image image, Point handler) {
        image.touchable = Touchable.enabled;
        image.addListener(new InputListener() {
            @Override public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (!view.canEdit()) return false;
                event.stop();
                dragging = true;
                pick(x, y);
                return true;
            }
            @Override public void touchDragged(InputEvent event, float x, float y, int pointer) { if (dragging) pick(x, y); }
            @Override public void touchUp(InputEvent event, float x, float y, int pointer, KeyCode button) {
                dragging = false;
                view.actions.flush();
            }
            private void pick(float x, float y) {
                handler.move(x, y);
                int rgb = Color.HSBtoRGB(hsv[0], hsv[1], hsv[2]) & 0xffffff;
                paint(rgb);
                view.patch("fixture.patch", object("color", rgb), false);
            }
        });
    }

    private interface Point { void move(float x, float y); }
}
