package dev.cloudfl4re.monokit.command;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.HandheldMicRecord;
import dev.cloudfl4re.monokit.model.MicrophoneState;
import dev.cloudfl4re.monokit.model.Stage;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class MicCommand {
    private final ServerRuntime runtime;

    public MicCommand(ServerRuntime runtime) {
        this.runtime = runtime;
    }

    public void execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            runtime.message(sender, "mic_usage");
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if ("give".equals(action)) {
            executeGive(sender, args);
            return;
        }
        if (!(sender instanceof Player player)) {
            throw new IllegalArgumentException("player_required");
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (runtime.items().isHandheldMic(held)) {
            executeHandheld(player, held, action, args);
            return;
        }
        var targetBlock = player.getTargetBlockExact(12);
        FixtureRecord stand = null;
        if (targetBlock != null) {
            stand = runtime.world().at(targetBlock);
            if (stand == null && runtime.items().blockKind(targetBlock.getType()) != null) {
                stand = runtime.world().adoptBlock(targetBlock, runtime.settings().fixtureLimit());
            }
        }
        if (stand == null || !stand.type().isMicStand()) {
            runtime.message(sender, "mic_target_required");
            return;
        }
        executeStand(player, stand, action, args);
    }

    private void executeGive(CommandSender sender, String[] args) {
        if (args.length < 3) {
            runtime.message(sender, "mic_usage");
            return;
        }
        Stage stage = findStageByNameOrId(args[2]);
        if (stage == null) throw new IllegalArgumentException("stage_not_found");
        Player target = args.length >= 4 ? Bukkit.getPlayerExact(args[3]) : (sender instanceof Player p ? p : null);
        if (target == null || !target.isOnline()) throw new IllegalArgumentException("player_required");
        String customName = args.length >= 5 ? args[4] : "";
        var created = runtime.microphones().createHandheld(stage.id().toString(), customName);
        var item = runtime.microphones().createHandheldItem(created);
        target.getInventory().addItem(item).values()
                .forEach(drop -> target.getWorld().dropItemNaturally(target.getLocation(), drop));
        runtime.message(sender, "mic_handheld_given", target.getName(), created.name, stage.name());
    }

    private void executeHandheld(Player player, ItemStack item, String action, String[] args) {
        HandheldMicRecord rec = runtime.microphones().ensureHandheldForItem(item, "");
        MicrophoneState cur = rec.micState();
        switch (action) {
            case "bind" -> {
                if (args.length < 3) {
                    runtime.message(player, "mic_usage");
                    return;
                }
                String raw = args[2].trim();
                if ("clear".equalsIgnoreCase(raw) || "none".equalsIgnoreCase(raw)) {
                    runtime.microphones().bindHandheld(rec.id, "", item);
                    runtime.message(player, "stage_unbound_mic", rec.name, "-");
                    return;
                }
                Stage stage = findStageByNameOrId(raw);
                if (stage == null) throw new IllegalArgumentException("stage_not_found");
                runtime.microphones().bindHandheld(rec.id, stage.id().toString(), item);
                runtime.message(player, "stage_bound", rec.name, stage.name());
            }
            case "toggle" -> {
                var patch = new JsonObject();
                patch.addProperty("enabled", !cur.enabled());
                runtime.microphones().patch(rec.id, rec.stageId, patch);
                runtime.message(player, !cur.enabled() ? "mic_handheld_on" : "mic_handheld_off", rec.name, stageName(rec.stageId));
            }
            case "monitor" -> {
                var patch = new JsonObject();
                patch.addProperty("earMonitor", !cur.earMonitor());
                runtime.microphones().patch(rec.id, rec.stageId, patch);
                runtime.message(player, !cur.earMonitor() ? "mic_ear_monitor_on" : "mic_ear_monitor_off", rec.name);
            }
            case "lock" -> {
                var patch = new JsonObject();
                patch.addProperty("locked", !cur.locked());
                runtime.microphones().patch(rec.id, rec.stageId, patch);
                runtime.message(player, !cur.locked() ? "mic_stand_locked" : "mic_stand_unlocked", rec.name);
            }
            case "gain" -> {
                if (args.length < 3) {
                    runtime.message(player, "mic_usage");
                    return;
                }
                double gain = parseGain(args[2]);
                var patch = new JsonObject();
                patch.addProperty("gain", gain);
                runtime.microphones().patch(rec.id, rec.stageId, patch);
                runtime.message(player, "mic_gain_set", rec.name, Math.round(gain * 100.0));
            }
            default -> runtime.message(player, "mic_usage");
        }
    }

    private void executeStand(Player player, FixtureRecord stand, String action, String[] args) {
        MicrophoneState cur = stand.micState();
        switch (action) {
            case "bind" -> {
                if (args.length < 3) {
                    runtime.message(player, "mic_usage");
                    return;
                }
                String raw = args[2].trim();
                if ("clear".equalsIgnoreCase(raw) || "none".equalsIgnoreCase(raw)) {
                    String prev = runtime.fixtures().unbindFixture(stand.id);
                    runtime.changed();
                    runtime.message(player, "stage_unbound_mic", stand.name, stageName(prev));
                    return;
                }
                Stage stage = findStageByNameOrId(raw);
                if (stage == null) throw new IllegalArgumentException("stage_not_found");
                runtime.fixtures().bindStage(stand.id, stage.id().toString());
                runtime.changed();
                runtime.message(player, "stage_bound", stand.name, stage.name());
            }
            case "toggle" -> {
                var next = runtime.fixtures().setMicStand(stand.id, cur.withEnabled(!cur.enabled(), cur.revision()));
                runtime.changed();
                runtime.message(player, next.enabled() ? "mic_stand_enabled" : "mic_stand_muted", stand.name);
            }
            case "monitor" -> {
                var next = runtime.fixtures().setMicStand(stand.id, cur.withEarMonitor(!cur.earMonitor(), cur.revision()));
                runtime.changed();
                runtime.message(player, next.earMonitor() ? "mic_ear_monitor_on" : "mic_ear_monitor_off", stand.name);
            }
            case "lock" -> {
                var next = runtime.fixtures().setMicStand(stand.id, cur.withLocked(!cur.locked(), cur.revision()));
                runtime.changed();
                runtime.message(player, next.locked() ? "mic_stand_locked" : "mic_stand_unlocked", stand.name);
            }
            case "kick" -> {
                runtime.microphones().kick(stand.id, stand.stageId);
                runtime.message(player, "mic_kicked_console");
            }
            case "gain" -> {
                if (args.length < 3) {
                    runtime.message(player, "mic_usage");
                    return;
                }
                double gain = parseGain(args[2]);
                runtime.fixtures().setMicStand(stand.id, cur.withGain(gain, cur.revision()));
                runtime.changed();
                runtime.message(player, "mic_gain_set", stand.name, Math.round(gain * 100.0));
            }
            default -> runtime.message(player, "mic_usage");
        }
    }

    private Stage findStageByNameOrId(String query) {
        if (query == null || query.isBlank()) return null;
        for (var stage : runtime.stages().all()) {
            if (stage.name().equalsIgnoreCase(query) || stage.id().toString().equalsIgnoreCase(query)) {
                return stage;
            }
        }
        return null;
    }

    private String stageName(String stageId) {
        Stage s = runtime.stages().find(stageId);
        return s != null ? s.name() : "-";
    }

    private static double parseGain(String raw) {
        try {
            double v = Double.parseDouble(raw);
            if (!Double.isFinite(v)) throw new IllegalArgumentException("invalid");
            double gain = v > 2.0 ? v / 100.0 : v;
            if (gain < MicrophoneState.MIN_GAIN || gain > MicrophoneState.MAX_GAIN) {
                throw new IllegalArgumentException("invalid");
            }
            return gain;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid");
        }
    }
}
