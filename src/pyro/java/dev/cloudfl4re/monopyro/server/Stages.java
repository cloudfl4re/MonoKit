package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.MonoPyro;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid = MonoPyro.ID)
public final class Stages {
    private static final Map<ServerLevel, Stage> ACTIVE = new IdentityHashMap<>();
    private static volatile WeakReference<MinecraftServer> server = new WeakReference<>(null);

    public static Stage of(ServerLevel level) {
        if (server.get() != level.getServer()) server = new WeakReference<>(level.getServer());
        return ACTIVE.computeIfAbsent(level, Stage::new);
    }

    public static MinecraftServer server() {
        MinecraftServer current = server.get();
        if (current != null && !current.isSameThread()) throw new IllegalStateException("Server thread required");
        return current;
    }

    public static List<Stage> allActive() {
        server();
        return List.copyOf(ACTIVE.values());
    }

    static void directoryChanged() {
        for (var stage : ACTIVE.values()) stage.desks().directoryChanged();
    }

    public static void detach(ServerLevel level, DeviceEntity device) {
        var stage = ACTIVE.get(level);
        if (stage != null) stage.unloaded(device);
    }

    public static void afterTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) of(level).tick();
    }

    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            var removed = ACTIVE.remove(level);
            if (ACTIVE.isEmpty()) clear();
            else if (removed != null) {
                removed.channels().unloaded();
                directoryChanged();
            }
        }
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        clear();
    }

    private static void clear() {
        ACTIVE.clear();
        server.clear();
        StageRegistry.clear();
    }

    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity().level() instanceof ServerLevel) {
            for (var stage : ACTIVE.values()) stage.desks().leave(event.getEntity().getUUID());
        }
    }

    public static void changeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity().level() instanceof ServerLevel) {
            for (var entry : ACTIVE.entrySet()) {
                if (entry.getKey().dimension().equals(event.getFrom())) entry.getValue().desks().leave(event.getEntity().getUUID());
            }
        }
    }

    private Stages() {}
}
