package dev.cloudfl4re.monopyro.console;

import arc.Core;
import arc.input.KeyCode;
import arc.scene.Scene;
import arc.scene.event.InputEvent;
import arc.scene.event.InputListener;
import arc.scene.event.Touchable;
import arc.scene.ui.TextField;
import arc.util.Disposable;
import com.github.squi2rel.arc.backend.minecraft.ArcRuntime;
import com.github.squi2rel.arc.runtime.ArcClientRuntime;
import com.github.squi2rel.arcworld.PanelDragHandle;
import com.github.squi2rel.arcworld.WorldPanel;
import com.github.squi2rel.arcworld.WorldUI;
import dev.cloudfl4re.monopyro.api.DeskPose;
import net.minecraft.client.Minecraft;
import org.joml.Quaternionf;

final class PanelMount implements AutoCloseable {
    static final int WIDTH = 1320, HEIGHT = 840;
    final ConsoleDrawables.BatchGroup root = ConsoleDrawables.batchGroup();
    final ConsoleDrawables.BatchGroup grip = ConsoleDrawables.batchGroup();
    final Scene scene;
    private final WorldPanel world;
    private PanelDragHandle handle;
    private Disposable capture;
    private float screenWidth = -1, screenHeight = -1;
    private float opening, lastAlpha = -1;

    PanelMount(boolean spatial, Runnable escape) {
        scene = spatial ? WorldUI.backend().createScene(WIDTH, HEIGHT) : ArcClientRuntime.scene();
        root.setBounds(0, 0, WIDTH, HEIGHT);
        root.setTransform(true);
        root.setOrigin(0, 0);
        grip.setTransform(false);
        root.addListener(new InputListener() {
            @Override
            public boolean touchDown(InputEvent event, float x, float y, int pointer, KeyCode button) {
                if (!(event.targetActor instanceof TextField)) scene.setKeyboardFocus(spatial ? null : root);
                return !event.handled;
            }

            @Override
            public boolean mouseMoved(InputEvent event, float x, float y) {
                return true;
            }

            @Override
            public boolean scrolled(InputEvent event, float x, float y, float amountX, float amountY) {
                return true;
            }

            @Override
            public boolean keyDown(InputEvent event, KeyCode key) {
                boolean editing = scene.getKeyboardFocus() instanceof TextField;
                if (key == KeyCode.escape) {
                    if (editing) scene.setKeyboardFocus(null);
                    else escape.run();
                    return true;
                }
                if (key == KeyCode.k && !editing) {
                    escape.run();
                    return true;
                }
                return false;
            }
        });
        scene.root.addChild(root);
        opening = spatial || reducedMotion() ? 1f : 0f;
        grip.setBounds(16, 780, 214, 48);
        root.addChild(grip);
        if (spatial) {
            world = WorldUI.attach(scene).renderMode(WorldPanel.RenderMode.DIRECT)
                    .renderStage(WorldPanel.RenderStage.AFTER_WORLD).vrInputMode(WorldPanel.VrInputMode.AUTO)
                    .anchor(WorldPanel.AnchorMode.ABSOLUTE)
                    .size(3.4f, 3.4f * HEIGHT / WIDTH);
            world.interactive = true;
            world.twoSided = true;
            world.depthTest = true;
            world.castShadow = false;
        } else {
            grip.touchable = Touchable.disabled;
            world = null;
            capture = ArcClientRuntime.captureInput(root);
            resize();
        }
    }

    private static boolean reducedMotion() {
        return Minecraft.getInstance().options.screenEffectScale().get() <= 0;
    }

    static DeskPose front(double offset) {
        var player = WorldUI.playerPose();
        double yaw = Math.toRadians(player.yaw());
        var q = new Quaternionf().rotationY((float) (Math.PI - yaw));
        return new DeskPose(player.x() - Math.sin(yaw) * 1.93 + Math.cos(yaw) * offset, player.y() - .04,
                player.z() + Math.cos(yaw) * 1.93 + Math.sin(yaw) * offset,
                q.x, q.y, q.z, q.w);
    }

    void resize() {
        if (opening < 1f) {
            opening = reducedMotion() ? 1f : Math.min(1f, opening + Math.min(.05f, Core.graphics.getDeltaTime()) / .16f);
        }
        float alpha = reducedMotion() ? 1f : (float) (1 - Math.pow(1 - opening, 3));
        if (alpha != lastAlpha) {
            root.color.a = alpha;
            lastAlpha = alpha;
            screenWidth = -1;
        }
        if (world != null) return;
        if (scene.getKeyboardFocus() == null) scene.setKeyboardFocus(root);
        float w = scene.getWidth(), h = scene.getHeight();
        if (screenWidth == w && screenHeight == h) return;
        screenWidth = w;
        screenHeight = h;
        float scale = Math.clamp(Math.min((w - 20) / WIDTH, (h - 20) / HEIGHT), .05f, 1.4f);
        root.setScale(scale);
        root.setPosition((w - WIDTH * scale) * .5f, (h - HEIGHT * scale) * .5f - (1f - alpha) * 6f);
    }

    void allowDrag(boolean allowed) {
        if (world == null) return;
        grip.touchable = allowed ? Touchable.enabled : Touchable.disabled;
        if (allowed && handle == null) handle = world.dragHandle(grip, WorldPanel.DragMode.SPHERE);
        if (!allowed && handle != null) {
            handle.cancel();
            handle.close();
            handle = null;
        }
    }

    boolean dragging() {
        return handle != null && handle.dragging();
    }

    void pose(DeskPose pose) {
        world.position(pose.x(), pose.y(), pose.z());
        world.rotation.set(pose.qx(), pose.qy(), pose.qz(), pose.qw());
    }

    DeskPose pose() {
        var pos = world.position;
        var q = world.rotation;
        return new DeskPose(pos.x, pos.y, pos.z, q.x, q.y, q.z, q.w);
    }

    @Override
    public void close() {
        allowDrag(false);
        if (capture != null) capture.dispose();
        scene.unfocus(root);
        root.remove();
        if (world != null) {
            world.close();
            ArcRuntime.disposeScene(scene);
        }
    }
}
