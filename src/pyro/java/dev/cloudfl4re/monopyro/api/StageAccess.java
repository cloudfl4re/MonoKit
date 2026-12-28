package dev.cloudfl4re.monopyro.api;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.world.entity.player.Player;

public final class StageAccess {
    private static final int LEVEL = 2;

    public static boolean manage(CommandSourceStack source) { return source.hasPermission(LEVEL); }

    public static boolean manage(Player player) { return player.hasPermissions(LEVEL); }

    private StageAccess() {}
}
