package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class GiveCommand {
    private final ServerRuntime runtime;

    public GiveCommand(ServerRuntime runtime) { this.runtime = runtime; }

    public void execute(CommandSender sender, String[] args) {
        if (args.length < 2 || args.length > 4) throw new IllegalArgumentException("invalid");
        String targetKind = args[1].toLowerCase(Locale.ROOT);
        Player player = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : sender instanceof Player p ? p : null;
        if (player == null) throw new IllegalArgumentException("player_required");
        int amount = args.length == 4 ? Integer.parseInt(args[3]) : 1;
        if (amount < 1 || amount > 64) throw new IllegalArgumentException("invalid");
        if ("wrench".equals(targetKind)) {
            for (int i = 0; i < amount; i++) {
                player.getInventory().addItem(runtime.items().createWrench())
                        .values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
            }
        } else if ("handheld_mic".equals(targetKind)) {
            for (int i = 0; i < amount; i++) {
                var rec = runtime.microphones().createHandheld("", "");
                player.getInventory().addItem(runtime.microphones().createHandheldItem(rec))
                        .values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
            }
        } else {
            FixtureKind kind = FixtureKind.valueOf(targetKind.toUpperCase(Locale.ROOT));
            if (!kind.hasBlockItem()) throw new IllegalArgumentException("invalid");
            ItemStack item = runtime.items().create(kind);
            item.setAmount(amount);
            player.getInventory().addItem(item).values().forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
        }
        runtime.message(sender, "given", player.getName(), amount, args[1]);
    }
}
