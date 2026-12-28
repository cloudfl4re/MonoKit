package dev.cloudfl4re.monopyro.console;

import arc.scene.Scene;
import arc.scene.ui.Label;
import arc.scene.ui.TextField;
import java.util.function.Function;

final class DraftInput {
    private final Scene scene;
    private final TextField field;
    private final Label error;
    private String formatted;
    private long invalidSince;

    DraftInput(Scene scene, TextField field, Label error, Function<String, String> update) {
        this.scene = scene;
        this.field = field;
        this.error = error;
        error.visible = false;
        field.setValidator(text -> !error.visible);
        field.changed(() -> {
            try {
                formatted = update.apply(field.getText());
                invalidSince = 0;
                error.visible = false;
            } catch (IllegalArgumentException invalid) {
                formatted = null;
                invalidSince = System.nanoTime();
            }
        });
    }

    void show(String value) {
        formatted = null;
        invalidSince = 0;
        error.visible = false;
        field.setText(value);
    }

    boolean invalid() {
        boolean focused = scene.getKeyboardFocus() == field;
        if (!focused && formatted != null) show(formatted);
        if (invalidSince == 0) return false;
        error.visible = !focused || System.nanoTime() - invalidSince > 400_000_000L;
        return true;
    }
}
