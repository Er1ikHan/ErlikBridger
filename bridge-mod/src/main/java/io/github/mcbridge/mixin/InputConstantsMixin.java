package io.github.mcbridge.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.sdl.SDLKeyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteBuffer;

/**
 * Prevents {@link InputConstants#isKeyDown(int)} from indexing out of bounds into SDL's keyboard
 * state buffer when bridged mods pass unmapped or legacy GLFW keycodes (such as {@code -1} or {@code >= buffer.limit()}).
 */
@Mixin(InputConstants.class)
public abstract class InputConstantsMixin {

    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true)
    private static void mcbridge$guardKeyBounds(int key, CallbackInfoReturnable<Boolean> cir) {
        if (key <= 0) {
            cir.setReturnValue(false);
            return;
        }
        ByteBuffer state = SDLKeyboard.SDL_GetKeyboardState();
        if (state == null || key >= state.limit()) {
            cir.setReturnValue(false);
        }
    }
}
