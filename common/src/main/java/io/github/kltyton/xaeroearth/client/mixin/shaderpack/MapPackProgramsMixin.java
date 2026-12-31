package io.github.kltyton.xaeroearth.client.mixin.shaderpack;

import io.github.kltyton.xaeroearth.client.render.shaderpack.MapPackTarget;
import java.util.function.Function;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Iris builds its shader table eagerly. Earth submits terrain and its shadow passes only. */
@Pseudo
@Mixin(targets = {"net.irisshaders.iris.pipeline.programs.ShaderMap",
        "net.coderbot.iris.pipeline.newshader.ShaderMap", "net.coderbot.iris.pipeline.programs.ShaderMap"}, remap = false)
abstract class MapPackProgramsMixin {
    @Redirect(method = "<init>(Ljava/util/function/Function;)V", require = 0,
            at = @At(value = "INVOKE", target = "Ljava/util/function/Function;apply(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object earth$terrainPrograms(Function<Object, Object> factory, Object key) {
        if (MapPackTarget.current() != null && key instanceof Enum<?> program
                && program.getDeclaringClass().getSimpleName().equals("ShaderKey")) {
            String name = program.name();
            if (!name.contains("TERRAIN") && !name.equals("TRANSLUCENT") && !name.equals("WATER")) return null;
        }
        return factory.apply(key);
    }
}
