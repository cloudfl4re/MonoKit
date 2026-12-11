package dev.cloudfl4re.monokit.client.mixin;

import dev.cloudfl4re.monokit.client.IterationRpCompatibility;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.include.IncludeGraph", remap = false)
abstract class IrisIncludeGraphMixin {
    @Inject(method = "readFile(Ljava/nio/file/Path;)Ljava/lang/String;", at = @At("RETURN"),
            cancellable = true, require = 0, remap = false)
    private static void monokit$patchIterationRpPlayerTaa(Path shaderFile, CallbackInfoReturnable<String> callback) {
        String source = callback.getReturnValue();
        String patched = IterationRpCompatibility.patchShader(shaderFile, source);
        if (!patched.equals(source)) {
            callback.setReturnValue(patched);
        }
    }
}
