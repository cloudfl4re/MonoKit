package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.server.ServerRuntime;
import dev.cloudfl4re.monokit.show.StageShow;
import java.util.Locale;
import java.util.Set;
import org.bukkit.command.CommandSender;

final class ShowCommand {
    private final ServerRuntime runtime;

    ShowCommand(ServerRuntime runtime) { this.runtime = runtime; }

    void execute(CommandSender sender, String[] args) {
        if (args.length <= 1 || args[1].equalsIgnoreCase("list")) {
            var shows = runtime.shows().all();
            if (shows.isEmpty()) runtime.message(sender, "show_empty");
            for (var show : shows) {
                var stage = runtime.stages().find(show.key().stageId());
                if (stage != null) runtime.message(sender, "show_entry", safe(stage.name()), safe(show.name()),
                        show.durationMs(), stage.id(), show.key().id());
            }
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        if (!Set.of("play", "pause", "stop", "seek", "nudge").contains(action) || args.length < 4
                || args.length > 5 || (args.length == 5 && (action.equals("pause") || action.equals("stop")))
                || (args.length == 4 && (action.equals("seek") || action.equals("nudge")))) {
            runtime.message(sender, "show_usage");
            return;
        }
        var stage = runtime.stages().all().stream()
                .filter(s -> s.id().toString().equalsIgnoreCase(args[2]) || s.name().equalsIgnoreCase(args[2]))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("stage_not_found"));
        var key = new StageShow.Key(stage.id().toString(), args[3]);
        Integer time = args.length == 5 ? Integer.valueOf(args[4]) : null;
        runtime.shows().control(key, action, time);
        runtime.message(sender, "show_" + action, safe(stage.name()), key.id());
    }

    private static String safe(String name) { return name.replace("<", "\\<"); }
}
