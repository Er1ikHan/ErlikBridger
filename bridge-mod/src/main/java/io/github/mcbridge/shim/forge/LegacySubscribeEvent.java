package io.github.mcbridge.shim.forge;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Runtime-retained replacement for Forge and NeoForge {@code @SubscribeEvent}. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface LegacySubscribeEvent {
    boolean receiveCanceled() default false;
}
