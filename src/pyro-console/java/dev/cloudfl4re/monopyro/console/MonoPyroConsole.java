package dev.cloudfl4re.monopyro.console;

import com.mojang.logging.LogUtils;
import java.util.function.Consumer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;

@Mod(value = "monokit_console", dist = Dist.CLIENT)
public final class MonoPyroConsole {
    public MonoPyroConsole(IEventBus bus) {
        if (!ModList.get().isLoaded("monokit") || !isCoreCompatible()) return;
        new ConsoleEvents(bus);
    }

    private static boolean isCoreCompatible() {
        var loader = MonoPyroConsole.class.getClassLoader();
        try {
            var deskView = Class.forName("dev.cloudfl4re.monopyro.api.DeskView", false, loader);
            deskView.getMethod("stageId");
            deskView.getMethod("unbound");
            Class.forName("dev.cloudfl4re.monopyro.api.DeviceInfo", false, loader).getMethod("stageId");
            var deviceKind = Class.forName("dev.cloudfl4re.monopyro.api.DeviceKind", false, loader);
            deviceKind.getField("CONFETTI");
            deviceKind.getField("TRIPLE_FLAME");
            deviceKind.getField("SPARK");
            Class.forName("dev.cloudfl4re.monopyro.api.DeviceMount", false, loader);
            Class.forName("dev.cloudfl4re.monopyro.api.StageInfo", false, loader);
            Class.forName("dev.cloudfl4re.monopyro.api.ShowTiming", false, loader);
            Class.forName("dev.cloudfl4re.monopyro.block.StageBlocks", false, loader).getField("PYRO_BINDER");
            Class.forName("dev.cloudfl4re.monopyro.net.ClientChannels", false, loader)
                    .getMethod("registerConsole", Consumer.class);
            return true;
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError error) {
            String coreVersion = ModList.get().getModContainerById("monokit")
                    .map(mod -> mod.getModInfo().getVersion().toString())
                    .orElse("unknown");
            LogUtils.getLogger().warn("MonoPyro Console 已自动休眠：当前 MonoPyro 核心（{}）缺少所需接口，不影响游戏启动与模组同步，更新核心后重启即可启用（{}）。",
                    coreVersion, error.toString());
            return false;
        }
    }
}
