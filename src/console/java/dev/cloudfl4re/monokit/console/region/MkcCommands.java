package dev.cloudfl4re.monokit.console.region;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.cloudfl4re.monokit.console.ConsoleHost;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = "monokit_console", value = Dist.CLIENT)
public final class MkcCommands {
    private MkcCommands() {}

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        var root = Commands.literal("mkc")
                .then(Commands.literal("tool").executes(ctx -> {
                    boolean active = MkcSelectionState.toggleTool();
                    String msg = active
                            ? "[MKC] 圈地模式已开启：空手或手持木棍，左键设 Pos1 (原点 0,0,0)，右键设 Pos2"
                            : "[MKC] 圈地模式已关闭";
                    ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                    return 1;
                }))
                .then(Commands.literal("pos1").executes(ctx -> {
                    BlockPos pos = targetOrFeet();
                    var level = Minecraft.getInstance().level;
                    if (pos == null || level == null) return 0;
                    MkcSelectionState.setPos1(level.dimension().location(), pos);
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[MKC] Pos1 (原点 0, 0, 0): " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()), false);
                    return 1;
                }))
                .then(Commands.literal("pos2").executes(ctx -> {
                    BlockPos pos = targetOrFeet();
                    var level = Minecraft.getInstance().level;
                    if (pos == null || level == null) return 0;
                    MkcSelectionState.setPos2(level.dimension().location(), pos);
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[MKC] Pos2: " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ()), false);
                    return 1;
                }))
                .then(Commands.literal("clear").executes(ctx -> {
                    MkcSelectionState.clear();
                    ctx.getSource().sendSuccess(() -> Component.literal("[MKC] 已清空选区并关闭圈地模式"), false);
                    return 1;
                }))
                .then(Commands.literal("info").executes(ctx -> {
                    var resolved = MkcAppDirResolver.resolve();
                    if (!MkcSelectionState.hasBoth()) {
                        ctx.getSource().sendSuccess(() -> Component.literal(
                                "[MKC] 选区未完整 · 导出目录: " + resolved.path() + " (" + resolved.source() + ")"), false);
                        return 1;
                    }
                    BlockPos p1 = MkcSelectionState.pos1();
                    BlockPos p2 = MkcSelectionState.pos2();
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            "[MKC] 原点(" + p1.getX() + "," + p1.getY() + "," + p1.getZ() + ") -> "
                                    + "(" + p2.getX() + "," + p2.getY() + "," + p2.getZ() + ") · "
                                    + MkcSelectionState.sizeX() + "×" + MkcSelectionState.sizeY() + "×" + MkcSelectionState.sizeZ()
                                    + " (" + MkcSelectionState.volume() + " 格) · 导出目录: " + resolved.path()), false);
                    return 1;
                }))
                .then(Commands.literal("export")
                        .executes(ctx -> {
                            MkcSceneExporter.exportAsync("");
                            return 1;
                        })
                        .then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
                            MkcSceneExporter.exportAsync(StringArgumentType.getString(ctx, "name"));
                            return 1;
                        })))
                .then(Commands.literal("exportdir")
                        .executes(ctx -> {
                            var resolved = MkcAppDirResolver.resolve();
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "[MKC] 当前导出目录: " + resolved.path() + " (" + resolved.source() + ")"), false);
                            return 1;
                        })
                        .then(Commands.argument("path", StringArgumentType.greedyString()).executes(ctx -> {
                            String arg = StringArgumentType.getString(ctx, "path").trim();
                            if ("auto".equalsIgnoreCase(arg)) {
                                ConsoleHost.setExportDirOverride("");
                                var resolved = MkcAppDirResolver.resolve();
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                        "[MKC] 已恢复自动识别目录: " + resolved.path()), false);
                            } else {
                                ConsoleHost.setExportDirOverride(arg);
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                        "[MKC] 已设置导出目录: " + arg), false);
                            }
                            return 1;
                        })));

        event.getDispatcher().register(root);
    }

    private static BlockPos targetOrFeet() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return null;
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            return hit.getBlockPos();
        }
        return mc.player.blockPosition();
    }
}
