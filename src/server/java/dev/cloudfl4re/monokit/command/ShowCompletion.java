package dev.cloudfl4re.monokit.command;

import dev.cloudfl4re.monokit.server.ServerRuntime;
import java.util.List;
import java.util.Locale;

final class ShowCompletion {
    private ShowCompletion() {}

    static List<String> values(ServerRuntime runtime, String[] args) {
        if (args.length == 2) return List.of("list", "play", "pause", "stop", "seek", "nudge");
        if (runtime == null || args[1].equalsIgnoreCase("list")) return List.of();
        if (args.length == 3) return runtime.stages().all().stream()
                .map(stage -> stage.name().contains(" ") ? stage.id().toString() : stage.name()).toList();
        if (args.length == 4) return runtime.shows().all().stream().filter(show -> {
            var stage = runtime.stages().find(show.key().stageId());
            return stage != null && (stage.name().equalsIgnoreCase(args[2]) || stage.id().toString().equalsIgnoreCase(args[2]));
        }).map(show -> show.key().id()).toList();
        if (args.length == 5) return switch (args[1].toLowerCase(Locale.ROOT)) {
            case "play", "seek" -> List.of("0", "10000", "30000", "60000");
            case "nudge" -> List.of("-5000", "-1000", "-100", "100", "1000", "5000");
            default -> List.of();
        };
        return List.of();
    }
}
