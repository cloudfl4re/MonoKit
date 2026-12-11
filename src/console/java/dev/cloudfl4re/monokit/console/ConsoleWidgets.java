package dev.cloudfl4re.monokit.console;

import arc.graphics.Color;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.Scene;
import arc.scene.event.Touchable;
import arc.scene.style.BaseDrawable;
import arc.scene.ui.Image;
import arc.scene.ui.Label;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.Slider;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextField;
import arc.util.Align;
import arc.util.Scaling;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

final class ConsoleWidgets {
    static final int WELL = 0x0a0a0b, BG = 0x0f0f10, PANEL = 0x151517, CARD = 0x1b1b1e, RAISED = 0x242428;
    static final int BORDER = 0x2b2b30, STRONG = 0x4a4a52, INK = 0xf2f2f3, DARK = 0x0d0d0f;
    static final int SECONDARY = 0xa1a1aa, MUTED = 0x6e6e77, OK = 0x4cc38a, OFF = 0xe5484d;
    static final BaseDrawable CARD_BOX = ConsoleDrawables.box(CARD, BORDER, 1, 10).highlight(true);
    static final BaseDrawable PANEL_BOX = ConsoleDrawables.box(PANEL, BORDER, 1, 12);
    static final BaseDrawable WELL_BOX = ConsoleDrawables.box(WELL, BORDER, 1, 8);
    static final BooleanSupplier ALWAYS = () -> true;
    static final BooleanSupplier NEVER = () -> false;

    record Scroll(ScrollPane pane, Group content, float height) {}

    private final Scene scene;
    private final Slider.SliderStyle sliderStyle = new Slider.SliderStyle();
    private final List<Runnable> bindings = new ArrayList<>();

    ConsoleWidgets(Scene scene) {
        this.scene = scene;
        sliderStyle.background = ConsoleDrawables.track(0x27272c, 4);
        sliderStyle.knobBefore = ConsoleDrawables.track(0xe4e4e7, 4);
        sliderStyle.knob = ConsoleDrawables.knob(0xffffff, 0x18181b, 14);
    }

    void clear() { bindings.clear(); }
    void bind(Runnable binding) { bindings.add(binding); }
    void refresh() { for (var binding : bindings) binding.run(); }

    static <T extends Element> T add(Group parent, T child, float x, float y, float width, float height) {
        child.setBounds(x, y, width, height);
        parent.addChild(child);
        return child;
    }

    static Image surface(Group parent, float x, float y, float w, float h, BaseDrawable drawable) {
        var image = new Image(drawable);
        image.setScaling(Scaling.stretch);
        image.touchable = Touchable.disabled;
        return add(parent, image, x, y, w, h);
    }

    Label text(Group parent, String value, float x, float y, float w, float h, float scale, int color, int align) {
        var label = new Label(value, scene.getStyle(Label.LabelStyle.class));
        label.setFontScale(scale);
        label.setColor(color(color));
        label.setEllipsis(true);
        label.setAlignment(align);
        label.touchable = Touchable.disabled;
        return add(parent, label, x, y, w, h);
    }

    Label text(Group parent, String value, float x, float y, float w, float h) {
        return text(parent, value, x, y, w, h, .84f, INK, Align.left);
    }

    Label liveText(Group parent, Supplier<String> value, float x, float y, float w, float h, int ink) {
        var label = text(parent, "", x, y, w, h, .82f, ink, Align.left);
        bind(() -> setText(label, value.get()));
        return label;
    }

    static void setText(Label label, String value) {
        if (!value.contentEquals(label.getText())) label.setText(value);
    }

    ConsoleDrawables.ActionButton button(Group parent, String title, float x, float y, float w, float h, Runnable action) {
        return button(parent, title, x, y, w, h, action, NEVER, ALWAYS, false, false);
    }

    ConsoleDrawables.ActionButton button(Group parent, String title, float x, float y, float w, float h,
                                         Runnable action, BooleanSupplier selected, BooleanSupplier enabled,
                                         boolean primary, boolean checkmark) {
        var element = ConsoleDrawables.actionButton(title, scene.getStyle(TextButton.TextButtonStyle.class),
                checkmark ? WELL : RAISED, INK, BORDER, 0xffffff, STRONG,
                INK, DARK, 0x52525b, 1, checkmark ? 5 : 8, !checkmark, primary, .84f,
                checkmark ? Align.center : 0, checkmark);
        add(parent, element, x, y, w, h);
        if (action != null) element.clicked(() -> { if (enabled.getAsBoolean()) action.run(); });
        bind(() -> {
            element.setActive(selected.getAsBoolean());
            element.setDisabled(!enabled.getAsBoolean());
        });
        return element;
    }

    TextField field(Group parent, String value, String hint, float x, float y, float w, float h, int limit) {
        var style = new TextField.TextFieldStyle(scene.getStyle(TextField.TextFieldStyle.class));
        style.background = ConsoleDrawables.box(WELL, BORDER, 1, 8).padX(10, 10);
        style.focusedBackground = ConsoleDrawables.box(PANEL, INK, 1, 8).padX(10, 10);
        style.selection = ConsoleDrawables.solid(0x3f3f46, 2);
        style.cursor = ConsoleDrawables.solid(INK, 1).minSize(2, 16);
        var field = add(parent, new TextField(value, style), x, y, w, h);
        field.setMessageText(hint);
        field.setMaxLength(limit);
        return field;
    }

    Scroll scroll(Group parent, float x, float y, float width, float height, float contentHeight) {
        float full = Math.max(height, contentHeight);
        var group = ConsoleDrawables.sizedBatchGroup(width - 8, full);
        group.setSize(width - 8, full);
        var style = new ScrollPane.ScrollPaneStyle();
        style.vScroll = ConsoleDrawables.solid(PANEL, 3).minSize(6, 6);
        style.vScrollKnob = ConsoleDrawables.solid(0x3a3a42, 3).minSize(6, 6);
        var pane = add(parent, new ScrollPane(group, style), x, y, width, height);
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);
        pane.setOverscroll(false, false);
        pane.setFlickScroll(false);
        pane.setCancelTouchFocus(false);
        return new Scroll(pane, group, full);
    }

    Slider slider(Group parent, String name, float min, float max, float step, float x, float y, float w,
                  DoubleSupplier value, DoubleFunction<String> format, DoubleConsumer change, BooleanSupplier enabled) {
        text(parent, name, x, y + 18, w - 76, 16, .8f, SECONDARY, Align.left);
        var label = text(parent, "--", x + w - 76, y + 18, 76, 16, .82f, INK, Align.right);
        var slider = add(parent, new Slider(min, max, step, false, sliderStyle), x, y, w, 18);
        slider.setRound(false);
        var state = new SliderState();
        slider.changed(() -> {
            if (!enabled.getAsBoolean()) return;
            state.value = Double.NaN;
            setText(label, format.apply(slider.getValue()));
            change.accept(slider.getValue());
        });
        bind(() -> {
            boolean disabled = !enabled.getAsBoolean();
            if (!Boolean.valueOf(disabled).equals(state.disabled)) {
                state.disabled = disabled;
                slider.setDisabled(disabled);
            }
            if (slider.isDragging()) return;
            double latest = value.getAsDouble();
            if (latest == state.value) return;
            state.value = latest;
            slider.setValue((float) Math.clamp(latest, min, max), false);
            setText(label, format.apply(latest));
        });
        return slider;
    }

    static Color color(int rgb) { return new Color((rgb << 8) | 255); }

    private static final class SliderState {
        double value = Double.NaN;
        Boolean disabled;
    }
}
