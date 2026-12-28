package dev.cloudfl4re.monopyro.client;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.neoforged.fml.ModList;

final class IrisCompat {
    private static final Object INSTANCE;
    private static final MethodHandle SHADER_IN_USE;
    private static final MethodHandle SHADOW_PASS;

    static {
        Object inst = null;
        MethodHandle inUse = null;
        MethodHandle shadow = null;
        if (ModList.get() != null && ModList.get().isLoaded("iris")) {
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                var lookup = MethodHandles.publicLookup();
                MethodHandle getInstance = lookup.findStatic(api, "getInstance", MethodType.methodType(api));
                inst = getInstance.invoke();
                inUse = lookup.findVirtual(api, "isShaderPackInUse", MethodType.methodType(boolean.class)).bindTo(inst);
                shadow = lookup.findVirtual(api, "isRenderingShadowPass", MethodType.methodType(boolean.class)).bindTo(inst);
            } catch (Throwable ignored) {
                inst = null;
                inUse = null;
                shadow = null;
            }
        }
        INSTANCE = inst;
        SHADER_IN_USE = inUse;
        SHADOW_PASS = shadow;
    }

    private IrisCompat() {}

    static boolean shaderPackActive() {
        if (SHADER_IN_USE == null) return false;
        try {
            return (boolean) SHADER_IN_USE.invokeExact();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean shadowPass() {
        if (SHADOW_PASS == null) return false;
        try {
            return (boolean) SHADOW_PASS.invokeExact();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean installed() {
        return INSTANCE != null;
    }
}
