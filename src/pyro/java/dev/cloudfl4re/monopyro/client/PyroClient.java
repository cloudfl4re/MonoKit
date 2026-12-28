package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.MonoPyro;
import dev.cloudfl4re.monopyro.block.StageBlocks;
import dev.cloudfl4re.monopyro.net.ClientChannels;
import dev.cloudfl4re.monopyro.net.CueBatch;
import dev.cloudfl4re.monopyro.net.Shot;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

@Mod(value = MonoPyro.ID, dist = Dist.CLIENT)
public final class PyroClient {
    private static final int MAX_ACTIVE = CueBatch.MAX_JETS;
    private static final Set<BlockPos> FIRING = new HashSet<>();
    private final ArrayDeque<CueBatch> waiting = new ArrayDeque<>();
    private final List<Sequence> active = new ArrayList<>();
    private final Map<BlockPos, JetSequence> jets = new HashMap<>();
    private final PyroAudio audio = new PyroAudio();
    private final ParticleBudget budget = new ParticleBudget();
    private final PyroPool pool = new PyroPool(budget);
    private boolean prewarmed;

    public PyroClient(IEventBus bus) {
        ClientChannels.registerEffects(this::accept);
        bus.addListener(DeviceModels::register);
        bus.addListener(this::renderers);
        bus.addListener(this::shaders);
        bus.addListener(this::resources);
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::render);
        NeoForge.EVENT_BUS.addListener(this::unload);
        NeoForge.EVENT_BUS.addListener(this::quit);
    }

    private void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(StageBlocks.DEVICE.get(), DeviceBlockEntityRenderer::new);
    }

    public static boolean isActivelyFiring(BlockPos pos) {
        return FIRING.contains(pos);
    }

    private void shaders(RegisterShadersEvent event) {
        try {
            PyroShaders.register(event);
            PyroRenderer.invalidatePipeline();
            prewarmed = false;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void resources(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> {
            clearState();
            PyroGpuCache.invalidateTextures();
            PyroRenderer.invalidatePipeline();
            prewarmed = false;
        });
    }

    private void accept(CueBatch batch) {
        var level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(batch.dimension())) return;
        if (waiting.size() >= 32) {
            var oldest = waiting.stream().filter(queued -> !queued.sustained()).findFirst();
            if (oldest.isPresent()) waiting.removeFirstOccurrence(oldest.get());
            else if (batch.sustained()) waiting.removeFirst();
            else return;
        }
        waiting.addLast(batch);
    }

    private void start(Minecraft mc, Shot shot, int live, boolean sustained) {
        double dist = mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(shot.origin());
        int detail = dist <= 48 * 48 ? 2 : dist <= 96 * 96 ? 1 : 0;
        if (live > 9500 || active.size() > 96) detail = 0;
        if (active.size() == MAX_ACTIVE) retire();
        Sequence sequence = switch (shot.kind()) {
            case FLAME -> new FlameSequence(shot, detail, pool);
            case TRIPLE_FLAME -> new TripleFlameSequence(shot, detail, pool);
            case SPARK -> new SparkSequence(shot, detail, pool);
            case FIREWORK -> new FireworkSequence(shot, detail, pool);
            case SMOKE -> new SmokeSequence(shot, detail, pool);
            case CONFETTI -> new ConfettiSequence(shot, detail, pool);
        };
        if (sustained && sequence instanceof JetSequence jet) {
            jet.hold();
            jets.put(shot.pos(), jet);
        }
        active.add(sequence);
    }

    private void synchronizeJets(Minecraft mc, List<Shot> shots, int live) {
        for (var jet : jets.values()) jet.present = false;
        for (var shot : shots) {
            var current = jets.get(shot.pos());
            if (current != null && current.shot.seed() == shot.seed() && current.shot.kind() == shot.kind()) {
                current.present = true;
                current.retarget(shot);
            }
        }
        jets.values().removeIf(jet -> {
            if (jet.present) return false;
            jet.release();
            return true;
        });
        for (var shot : shots) {
            if (!jets.containsKey(shot.pos())) start(mc, shot, live, true);
        }
    }

    private void retire() {
        for (int i = 0; i < active.size(); i++) {
            if (active.get(i) instanceof JetSequence jet && !jet.held()) {
                if (jet instanceof SmokeSequence smoke) smoke.volumeMix = 0;
                active.remove(i);
                return;
            }
        }
        var first = active.removeFirst();
        jets.remove(first.shot.pos(), first);
    }

    private void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        if (!prewarmed) {
            prewarmed = true;
            PyroGpuCache.prewarm();
        }
        pool.tick(mc.level);
        long now = mc.level.getGameTime();
        int live = pool.activeCount();
        budget.begin(live);
        while (!waiting.isEmpty() && waiting.peekFirst().start() <= now) {
            var cue = waiting.removeFirst();
            if (cue.dimension().equals(mc.level.dimension().location())) {
                if (cue.sustained()) synchronizeJets(mc, cue.shots(), live);
                else for (Shot shot : cue.shots()) start(mc, shot, live, false);
            }
        }
        audio.begin(mc.gameRenderer.getMainCamera().getPosition());
        FIRING.clear();
        active.removeIf(sequence -> {
            if (!sequence.advance(audio)) return true;
            if (!(sequence instanceof JetSequence jet) || jet.age <= jet.sprayTicks) FIRING.add(sequence.shot.pos());
            return false;
        });
        audio.mix();
    }

    private void render(RenderLevelStageEvent event) {
        PyroRenderer.render(event, pool, active);
    }

    private void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) clearAll();
    }

    private void quit(ClientPlayerNetworkEvent.LoggingOut event) {
        clearAll();
    }

    private void clearState() {
        FIRING.clear();
        waiting.clear();
        audio.clear();
        jets.clear();
        active.clear();
        pool.clear();
    }

    private void clearAll() {
        clearState();
        PyroGpuCache.clear();
        PyroRenderer.invalidatePipeline();
        prewarmed = false;
    }
}
