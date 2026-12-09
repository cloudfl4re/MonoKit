package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.SpeakerChannel;
import dev.cloudfl4re.monokit.model.SpeakerState;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import java.util.Locale;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class SpeakerCommand {
    private final ServerRuntime runtime;

    public SpeakerCommand(ServerRuntime runtime) {
        this.runtime = runtime;
    }

    public void execute(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            throw new IllegalArgumentException("player_required");
        }
        if (args.length < 2) {
            runtime.message(sender, "speaker_usage");
            return;
        }
        var targetBlock = player.getTargetBlockExact(12);
        if (targetBlock == null) {
            runtime.message(sender, "speaker_look_required");
            return;
        }
        FixtureRecord record = runtime.world().at(targetBlock);
        if (record == null && runtime.items().blockKind(targetBlock.getType()) != null) {
            record = runtime.world().adoptBlock(targetBlock, runtime.settings().fixtureLimit());
        }
        if (record == null || !record.type().isSpeaker()) {
            runtime.message(sender, "speaker_look_required");
            return;
        }
        SpeakerState current = record.speakerState();
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "info" -> runtime.message(sender, "speaker_info",
                    record.name,
                    channelLabel(current.channel()),
                    current.videoTarget().isEmpty() ? "自动跟随" : current.videoTarget(),
                    Math.round(current.gain() * 100.0),
                    Math.round(current.maxDistance()),
                    current.enabled() ? "开启" : "静音");
            case "channel" -> {
                SpeakerChannel nextCh = args.length >= 3
                        ? SpeakerChannel.parseStrict(args[2])
                        : current.channel().next();
                runtime.fixtures().setSpeaker(record.id, current.withChannel(nextCh, current.revision()));
                runtime.changed();
                runtime.message(sender, "speaker_channel_" + nextCh.serialized(), record.name);
            }
            case "toggle" -> {
                SpeakerState next = runtime.fixtures().toggleSpeakerEnabled(record.id);
                runtime.changed();
                runtime.message(sender, next.enabled() ? "speaker_enabled" : "speaker_muted", record.name);
            }
            case "bind" -> {
                if (args.length < 3) {
                    runtime.message(sender, "speaker_usage");
                    return;
                }
                String raw = args[2].trim();
                String target = ("auto".equalsIgnoreCase(raw) || "clear".equalsIgnoreCase(raw)) ? "" : raw;
                if (!target.isEmpty()) {
                    int slash = target.indexOf('/');
                    if (slash <= 0 || slash >= target.length() - 1 || target.length() > SpeakerState.MAX_TARGET_LENGTH) {
                        throw new IllegalArgumentException("invalid");
                    }
                }
                runtime.fixtures().setSpeaker(record.id, current.withVideoTarget(target, current.revision()));
                runtime.changed();
                runtime.message(sender, target.isEmpty() ? "speaker_bind_auto" : "speaker_bound_screen",
                        record.name, target);
            }
            case "gain" -> {
                if (args.length < 3) {
                    runtime.message(sender, "speaker_usage");
                    return;
                }
                double val = parseDouble(args[2]);
                double gain = val > 2.0 ? val / 100.0 : val;
                if (gain < SpeakerState.MIN_GAIN || gain > SpeakerState.MAX_GAIN) {
                    throw new IllegalArgumentException("invalid");
                }
                SpeakerState next = new SpeakerState(current.enabled(), current.channel(), gain,
                        current.maxDistance(), current.videoTarget(), current.revision());
                runtime.fixtures().setSpeaker(record.id, next);
                runtime.changed();
                runtime.message(sender, "speaker_gain_set", record.name, Math.round(gain * 100.0));
            }
            case "range" -> {
                if (args.length < 3) {
                    runtime.message(sender, "speaker_usage");
                    return;
                }
                double dist = parseDouble(args[2]);
                if (dist < SpeakerState.MIN_DISTANCE || dist > SpeakerState.MAX_DISTANCE) {
                    throw new IllegalArgumentException("invalid");
                }
                SpeakerState next = new SpeakerState(current.enabled(), current.channel(), current.gain(),
                        dist, current.videoTarget(), current.revision());
                runtime.fixtures().setSpeaker(record.id, next);
                runtime.changed();
                runtime.message(sender, "speaker_range_set", record.name, Math.round(dist));
            }
            default -> runtime.message(sender, "speaker_usage");
        }
    }

    private static double parseDouble(String raw) {
        try {
            double v = Double.parseDouble(raw);
            if (!Double.isFinite(v)) throw new IllegalArgumentException("invalid");
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid");
        }
    }

    private static String channelLabel(SpeakerChannel channel) {
        return switch (channel) {
            case LEFT -> "左声道";
            case RIGHT -> "右声道";
            case MONO -> "二合一单声道";
        };
    }
}
