package dev.cloudfl4re.monopyro.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import dev.cloudfl4re.monopyro.api.StageAccess;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class StageCommands {
    public static void register(RegisterCommandsEvent event) {
        var root = literal("monopyro").requires(StageAccess::manage);
        root.then(literal("console").executes(StageActions::console));
        root.then(literal("fire")
                .then(literal("at").then(argument("pos", BlockPosArgument.blockPos()).executes(StageActions::fireAt)))
                .then(literal("group").then(argument("groups", StringArgumentType.greedyString())
                        .suggests(StageSuggestions::multi).executes(StageActions::fireGroups))));
        root.then(literal("set").then(set(false)).then(set(true)));
        root.then(group());
        root.then(stage());
        event.getDispatcher().register(root);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> stage() {
        var root = literal("stage");
        root.then(literal("list").executes(StageActions::listStages));
        root.then(literal("create").then(argument("name", StringArgumentType.greedyString()).executes(StageActions::createStage)));
        root.then(literal("rename").then(stageTarget().then(argument("name", StringArgumentType.greedyString())
                .executes(StageActions::renameStage))));
        root.then(literal("delete").then(stageTarget().executes(StageActions::deleteStage)));
        root.then(literal("binder").then(stageTarget()
                .executes(ctx -> StageActions.binder(ctx, ctx.getSource().getPlayerOrException()))
                .then(argument("player", EntityArgument.player())
                        .executes(ctx -> StageActions.binder(ctx, EntityArgument.getPlayer(ctx, "player"))))));
        root.then(literal("bind").then(stageTarget().then(argument("pos", BlockPosArgument.blockPos())
                .executes(ctx -> StageActions.bind(ctx, true)))));
        root.then(literal("unbind").then(argument("pos", BlockPosArgument.blockPos())
                .executes(ctx -> StageActions.bind(ctx, false))));
        return root;
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> stageTarget() {
        return argument("stage", StringArgumentType.string()).suggests(StageSuggestions::stages);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> set(boolean byGroup) {
        var option = argument("key", StringArgumentType.word())
                .suggests((ctx, builder) -> StageSuggestions.keys(ctx, builder, byGroup))
                .then(argument("value", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> StageSuggestions.values(ctx, builder, byGroup))
                        .executes(ctx -> StageActions.configure(ctx, byGroup)));
        if (byGroup) return literal("group").then(argument("name", StringArgumentType.string()).suggests(StageSuggestions::groups).then(option));
        return literal("at").then(argument("pos", BlockPosArgument.blockPos()).then(option));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> group() {
        var root = literal("group");
        root.then(literal("list").executes(StageActions::list));
        root.then(literal("create").then(argument("name", StringArgumentType.greedyString())
                .executes(ctx -> StageActions.group(ctx, "create"))));
        root.then(literal("delete").then(argument("name", StringArgumentType.string()).suggests(StageSuggestions::groups)
                .executes(ctx -> StageActions.group(ctx, "delete"))));
        for (String action : List.of("add", "remove")) {
            root.then(literal(action).then(argument("name", StringArgumentType.string()).suggests(StageSuggestions::groups)
                    .then(argument("pos", BlockPosArgument.blockPos()).executes(ctx -> StageActions.group(ctx, action)))));
        }
        root.then(literal("area").then(argument("name", StringArgumentType.string()).suggests(StageSuggestions::groups)
                .then(argument("from", BlockPosArgument.blockPos()).then(argument("to", BlockPosArgument.blockPos())
                        .executes(ctx -> StageActions.group(ctx, "area"))))));
        return root;
    }

    private StageCommands() {}
}
