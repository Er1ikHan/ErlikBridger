package io.github.mcbridge.mixin;

import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

/**
 * Prevents {@link java.util.NoSuchElementException} inside vanilla MC 26.3 model constructors
 * when legacy mods pass older {@code LayerDefinition} hierarchies to {@link ModelPart#getChild(String)}.
 */
@Mixin(ModelPart.class)
public abstract class ModelPartMixin {

    @Shadow
    @Final
    private Map<String, ModelPart> children;

    @Shadow
    public abstract List<ModelPart> getAllParts();

    @Inject(method = "getChild", at = @At("HEAD"), cancellable = true)
    private void mcbridge$safeGetChild(String name, CallbackInfoReturnable<ModelPart> cir) {
        if (name != null && this.children.containsKey(name)) {
            return;
        }
        if (name != null) {
            for (ModelPart sub : this.getAllParts()) {
                if (sub != (Object) this && sub.hasChild(name)) {
                    cir.setReturnValue(sub.getChild(name));
                    return;
                }
            }
        }
        cir.setReturnValue(new ModelPart(List.of(), Map.of()));
    }
}
