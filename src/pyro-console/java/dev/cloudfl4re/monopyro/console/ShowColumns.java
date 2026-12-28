package dev.cloudfl4re.monopyro.console;

import arc.scene.Group;
import arc.util.Align;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import java.util.List;

import static dev.cloudfl4re.monopyro.console.ConsoleWidgets.*;
import static dev.cloudfl4re.monopyro.console.Lang.t;

final class ShowColumns {
    static final List<DeviceKind> ORDER = List.of(DeviceKind.FLAME, DeviceKind.TRIPLE_FLAME, DeviceKind.SPARK,
            DeviceKind.SMOKE, DeviceKind.FIREWORK, DeviceKind.CONFETTI);
    static final int GAP = 8;
    static final int WIDTH = (PanelMount.WIDTH - 32 - GAP * (ORDER.size() - 1)) / ORDER.size();
    static final int PADDING = 12;
    static final int INNER = WIDTH - 2 * PADDING;

    private ShowColumns() {}

    static int accent(DeviceKind kind) {
        return switch (kind) {
            case FLAME -> 0xffa15c;
            case TRIPLE_FLAME -> 0xff6b35;
            case SPARK -> 0xffe066;
            case SMOKE -> 0x84d4ef;
            case FIREWORK -> 0xc5abff;
            case CONFETTI -> 0xff78b6;
        };
    }

    static int left(DeviceKind kind) {
        return 16 + (WIDTH + GAP) * ORDER.indexOf(kind);
    }

    static int heading(DeskPanel panel, ConsoleWidgets ui, Group body, DeviceKind kind, int y) {
        int x = left(kind);
        int count = (int) panel.session.directory.devicesInStage(panel.selection.stageId).stream()
                .filter(d -> d.kind() == kind).count();
        x += PADDING;
        surface(body, x, y + 4, 4, 22, ConsoleDrawables.solid(accent(kind), 2));
        ui.text(body, Lang.device(kind), x + 12, y, INNER - 72, 30, .94f, INK, Align.left);
        ui.text(body, t("unit_count", count), x + INNER - 60, y, 60, 30, .78f, SECONDARY, Align.right);
        return count;
    }
}
