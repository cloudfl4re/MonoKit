package dev.cloudfl4re.monokit.client.audio;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.cloudfl4re.monokit.items.FixtureItemRegistry;
import dev.cloudfl4re.monokit.model.SpeakerChannel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class SpeakerOverlayRenderer {
    private static final double BADGE_MAX_DIST_SQ = 96.0 * 96.0;
    private static boolean showingActionBar;
    private static java.util.UUID lastFeedbackSpeakerId;
    private static long lastFeedbackUntilMs;

    private SpeakerOverlayRenderer() {
    }

    public static void notifySpeakerUpdated(ClientSpeaker speaker) {
        if (speaker == null || speaker.kind() == null || !speaker.kind().isRoomSpeaker()) return;
        var mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return;
        if (mc.hitResult instanceof BlockHitResult bhr) {
            ClientSpeaker looked = ClientSpeakers.byPos(bhr.getBlockPos());
            if (looked != null && looked.id().equals(speaker.id())) {
                lastFeedbackSpeakerId = speaker.id();
                lastFeedbackUntilMs = System.currentTimeMillis() + 2600L;
            }
        }
    }

    public static boolean isHoldingSpeakerTool() {
        var mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return false;
        return isTool(mc.player.getMainHandItem()) || isTool(mc.player.getOffhandItem());
    }

    private static boolean isTool(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        var item = stack.getItem();
        return item == FixtureItemRegistry.wrench() || item == FixtureItemRegistry.stageBinder();
    }

    private static boolean isHoldingHandheldMic(Minecraft mc) {
        if (mc.player == null) return false;
        return mc.player.getMainHandItem().is(FixtureItemRegistry.handheldMic())
                || mc.player.getOffhandItem().is(FixtureItemRegistry.handheldMic());
    }

    public static void tickActionBar() {
        var mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) {
            showingActionBar = false;
            return;
        }
        boolean holdingTool = isHoldingSpeakerTool();
        if (mc.hitResult instanceof BlockHitResult bhr) {
            ClientSpeaker speaker = ClientSpeakers.byPos(bhr.getBlockPos());
            if (speaker != null && (holdingTool
                    || (speaker.id().equals(lastFeedbackSpeakerId) && System.currentTimeMillis() < lastFeedbackUntilMs))) {
                String chText = channelName(speaker.channel());
                String bindText = describeBinding(speaker);
                String status = speaker.enabled() ? "开启" : "静音";
                String line = String.format("%s · [%s] · %s · 增益 %d%% · 听距 %d格 · %s",
                        speaker.name(),
                        chText,
                        bindText,
                        Math.round(speaker.gain() * 100.0),
                        Math.round(speaker.maxDistance()),
                        status);
                mc.player.displayClientMessage(Component.literal(line), true);
                showingActionBar = true;
                return;
            }
            if (holdingTool) {
                ClientMic mic = ClientMicrophones.byPos(bhr.getBlockPos());
                if (mic != null) {
                    String status = mic.locked() ? "已锁定" : (mic.isLive() ? "占麦中: " + mic.activeUserName() : (mic.enabled() ? "待命" : "静音"));
                    String stageText = mic.stageId().isEmpty() ? "未绑舞台" : "已绑舞台";
                    String monitor = mic.earMonitor() ? "耳返开" : "耳返关";
                    String line = String.format("%s · %s · %s · 增益 %d%% · %s",
                            mic.name(),
                            stageText,
                            status,
                            Math.round(mic.gain() * 100.0),
                            monitor);
                    mc.player.displayClientMessage(Component.literal(line), true);
                    showingActionBar = true;
                    return;
                }
            }
        }
        if (isHoldingHandheldMic(mc)) {
            ClientMic active = ClientMicrophones.activeForPlayer(mc.player.getUUID());
            if (active != null && !active.stand()) {
                String line = String.format("%s · [开麦中] · %s · 增益 %d%%",
                        active.name(),
                        active.earMonitor() ? "耳返开" : "耳返关",
                        Math.round(active.gain() * 100.0));
                mc.player.displayClientMessage(Component.literal(line), true);
                showingActionBar = true;
                return;
            }
        }
        showingActionBar = false;
    }

    private static String describeBinding(ClientSpeaker speaker) {
        if (!speaker.videoTarget().isEmpty()) return speaker.videoTarget();
        String resolved = VideoPlayerAudioBridge.resolvedAutoTarget(speaker);
        if (!resolved.isEmpty()) return "自动绑屏(" + resolved + ")";
        if (speaker.kind() != null && speaker.kind().isRoomSpeaker()) return "未检测到观影区";
        return "自动绑屏";
    }

    public static void render(RenderLevelStageEvent event) {
        if (!isHoldingSpeakerTool()) return;
        var all = ClientSpeakers.all();
        var mics = ClientMicrophones.all();
        if (all.isEmpty() && mics.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (mc == null || mc.font == null) return;

        var camera = event.getCamera();
        Vec3 camPos = camera.getPosition();
        PoseStack pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        var font = mc.font;

        for (var speaker : all) {
            Vec3 anchor = speaker.badgeAnchor();
            double dx = anchor.x - camPos.x;
            double dy = anchor.y - camPos.y;
            double dz = anchor.z - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > BADGE_MAX_DIST_SQ) continue;

            String badge = speaker.enabled() ? channelBadge(speaker.channel()) : "[OFF]";
            int color = speaker.enabled() ? channelColor(speaker.channel()) : 0xFFA1A1AA;
            float dist = (float) Math.sqrt(distSq);
            float scale = Math.clamp(0.025f + dist * 0.00045f, 0.025f, 0.06f);

            pose.pushPose();
            pose.translate(dx, dy, dz);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(scale, -scale, scale);

            float x = -font.width(badge) * 0.5f;
            font.drawInBatch(
                    badge,
                    x,
                    -4.0f,
                    color,
                    false,
                    pose.last().pose(),
                    buffers,
                    Font.DisplayMode.SEE_THROUGH,
                    0x90101014,
                    LightTexture.FULL_BRIGHT
            );
            pose.popPose();
        }
        for (var mic : mics) {
            if (!mic.stand()) continue;
            Vec3 anchor = mic.badgeAnchor();
            double dx = anchor.x - camPos.x;
            double dy = anchor.y - camPos.y;
            double dz = anchor.z - camPos.z;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq > BADGE_MAX_DIST_SQ) continue;

            String badge = mic.locked() ? "[LOCK]" : (mic.isLive() ? "[MIC · " + mic.activeUserName() + "]" : "[MIC]");
            int color = mic.locked() ? 0xFFEF4444 : (mic.isLive() ? 0xFF22C55E : 0xFFE4E4E7);
            float dist = (float) Math.sqrt(distSq);
            float scale = Math.clamp(0.025f + dist * 0.00045f, 0.025f, 0.06f);

            pose.pushPose();
            pose.translate(dx, dy, dz);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(scale, -scale, scale);

            float x = -font.width(badge) * 0.5f;
            font.drawInBatch(
                    badge,
                    x,
                    -4.0f,
                    color,
                    false,
                    pose.last().pose(),
                    buffers,
                    Font.DisplayMode.SEE_THROUGH,
                    0x90101014,
                    LightTexture.FULL_BRIGHT
            );
            pose.popPose();
        }
        buffers.endBatch();
    }

    private static String channelBadge(SpeakerChannel channel) {
        return switch (channel) {
            case LEFT -> "[L]";
            case RIGHT -> "[R]";
            case MONO -> "[M]";
        };
    }

    private static String channelName(SpeakerChannel channel) {
        return switch (channel) {
            case LEFT -> "左声道";
            case RIGHT -> "右声道";
            case MONO -> "二合一单声道";
        };
    }

    private static int channelColor(SpeakerChannel channel) {
        return switch (channel) {
            case LEFT -> 0xFF38BDF8;
            case RIGHT -> 0xFFF59E0B;
            case MONO -> 0xFFF4F4F5;
        };
    }
}
