package dev.cloudfl4re.monokit.console;

import dev.cloudfl4re.monokit.client.ClientBridge;
import net.neoforged.fml.ModList;

final class ClientBridgeHook {
    private static final String CORE_MOD_ID = "monokit";

    private ClientBridgeHook() {}

    static void install() {
        if (ModList.get().isLoaded(CORE_MOD_ID)) {
            BridgeImpl.install();
        }
    }

    static String renderStatus() {
        if (ModList.get().isLoaded(CORE_MOD_ID)) {
            return BridgeImpl.renderStatus();
        }
        return "";
    }

    static String videoScreensJson() {
        if (ModList.get().isLoaded(CORE_MOD_ID)) {
            return BridgeImpl.videoScreensJson();
        }
        return "[]";
    }

    private static final class BridgeImpl {
        private static void install() {
            ClientBridge.attachConsole(ConsoleHost::toggle, ConsoleHost::endpoint, ConsoleHost::close, ConsoleHost::credentials);
        }

        private static String renderStatus() {
            return ClientBridge.renderStatus();
        }

        private static String videoScreensJson() {
            return ClientBridge.videoScreensJson();
        }
    }
}
