package io.github.mcbridge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Locale;

/** Fixes case-sensitive Tabula model lookup in Ice and Fire Fabric 26.3 beta (e.g. firedragon_Ground -> firedragon_ground). */
@Pseudo
@Mixin(targets = "com.github.alexthe666.iceandfire.client.model.util.TabulaModelHandlerHelper", remap = false)
public abstract class IceAndFireTabulaMixin {
    @ModifyVariable(method = "loadTabulaModel", at = @At("HEAD"), argsOnly = true, remap = false)
    private static String mcbridge$fixCaseSensitiveTabulaPath(String path) {
        if (path == null) {
            return null;
        }
        String normalized = path.startsWith("/") ? path : "/" + path;
        if (!normalized.endsWith(".tbl")) {
            normalized = normalized + ".tbl";
        }
        ClassLoader cl = IceAndFireTabulaMixin.class.getClassLoader();
        String lookup = normalized.substring(1);
        if (cl.getResource(lookup) == null) {
            String lower = normalized.toLowerCase(Locale.ROOT);
            if (cl.getResource(lower.substring(1)) != null) {
                return lower;
            }
        }
        return path;
    }
}
