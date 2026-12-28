package dev.cloudfl4re.monopyro.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Parameter;
import dev.cloudfl4re.monopyro.server.StageError;
import dev.cloudfl4re.monopyro.server.StageRegistry;
import dev.cloudfl4re.monopyro.server.Stages;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;

final class StageSuggestions {
    static CompletableFuture<Suggestions> stages(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        String input = builder.getRemainingLowerCase();
        for (var stage : StageRegistry.of(context.getSource().getServer()).all()) {
            String name = StringArgumentType.escapeIfRequired(stage.name());
            if (name.toLowerCase(Locale.ROOT).startsWith(input) || stage.name().toLowerCase(Locale.ROOT).startsWith(input)) {
                builder.suggest(name);
            }
            String id = stage.id().toString();
            if (!input.isEmpty() && id.startsWith(input)) builder.suggest(id);
        }
        return builder.buildFuture();
    }

    static CompletableFuture<Suggestions> groups(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        if (context.getSource().getLevel() == null) return builder.buildFuture();
        var names = Stages.of(context.getSource().getLevel()).groups();
        return SharedSuggestionProvider.suggest(names.stream().map(StringArgumentType::escapeIfRequired), builder);
    }

    static CompletableFuture<Suggestions> multi(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        if (context.getSource().getLevel() == null) return builder.buildFuture();
        String input = builder.getRemaining();
        int index = input.lastIndexOf(' ') + 1;
        var names = Stages.of(context.getSource().getLevel()).groups();
        var used = Arrays.asList(input.substring(0, index).split(" +"));
        return SharedSuggestionProvider.suggest(names.stream().filter(n -> !used.contains(n)), builder.createOffset(builder.getStart() + index));
    }

    private static EnumSet<DeviceKind> kinds(CommandContext<CommandSourceStack> context, boolean byGroup) {
        var kinds = EnumSet.noneOf(DeviceKind.class);
        var level = context.getSource().getLevel();
        if (level == null) return kinds;
        try {
            for (var device : StageActions.targets(context, Stages.of(level), byGroup)) kinds.add(device.kind());
        } catch (StageError missing) {
            return kinds;
        }
        return kinds;
    }

    static CompletableFuture<Suggestions> keys(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder, boolean byGroup) {
        var kinds = kinds(context, byGroup);
        for (var key : Parameter.values()) {
            if (key.key().startsWith(builder.getRemainingLowerCase()) && kinds.stream().anyMatch(key::applies)) {
                builder.suggest(key.key());
            }
        }
        if ("name".startsWith(builder.getRemainingLowerCase())) builder.suggest("name");
        return builder.buildFuture();
    }

    static CompletableFuture<Suggestions> values(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder, boolean byGroup) {
        String key = StringArgumentType.getString(context, "key");
        if (key.equals("color") && kinds(context, byGroup).stream().noneMatch(Parameter.COLOR::applies)
                || key.equals("linger") && kinds(context, byGroup).stream().noneMatch(Parameter.LINGER::applies)) {
            return builder.buildFuture();
        }
        List<String> values = switch (key) {
            case "length" -> List.of("2", "3", "6", "10", "12", "16", "20", "24", "32", "48", "64", "96");
            case "duration" -> List.of("0.1", "0.25", "0.35", "0.4", "0.6", "1", "2");
            case "spread" -> List.of("10", "15", "20", "28", "32", "35", "45", "60");
            case "fall" -> List.of("3", "5", "7", "9", "12");
            case "linger" -> List.of("0", "3", "5", "8", "12", "18", "30");
            case "yaw" -> List.of("0", "45", "90", "135", "180", "225", "270", "315");
            case "tilt" -> List.of("0", "15", "30", "45", "60", "90", "120", "135", "150", "180");
            case "mount" -> List.of("floor", "wall", "ceiling");
            case "diameter" -> List.of("8", "16", "20", "32", "48");
            case "width" -> List.of("0.8", "1.2", "1.8", "2.4", "3", "4", "6");
            case "dissipation" -> List.of("0.5", "1", "1.5", "2", "2.5", "3");
            case "light", "density" -> List.of("0", "25", "50", "75", "100", "125", "150", "200");
            case "color" -> List.of("random", "FF9329", "FFD069", "FF504E", "52AAFF", "E1BCFF", "FFFFFF");
            case "shape" -> List.of("random", "sphere", "willow", "ring");
            default -> List.of();
        };
        return SharedSuggestionProvider.suggest(values, builder);
    }

    private StageSuggestions() {}
}
