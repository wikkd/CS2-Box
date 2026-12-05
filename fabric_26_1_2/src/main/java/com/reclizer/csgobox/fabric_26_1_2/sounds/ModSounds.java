package com.reclizer.csgobox.fabric_26_1_2.sounds;

import com.google.common.base.Suppliers;
import com.reclizer.csgobox.fabric_26_1_2.CsgoBox;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.function.Supplier;

public final class ModSounds {
    private ModSounds() {
    }

    private static Supplier<SoundEvent> registerSoundEvent(String name) {
        Identifier id = Identifier.fromNamespaceAndPath(CsgoBox.MODID, name);
        return Suppliers.memoize(() -> Registry.register(
                BuiltInRegistries.SOUND_EVENT, id,
                SoundEvent.createVariableRangeEvent(id)));
    }

    public static final Supplier<SoundEvent> CS_DITA = registerSoundEvent("cs_dita");
    public static final Supplier<SoundEvent> CS_OPEN = registerSoundEvent("cs_open");
    public static final Supplier<SoundEvent> CS_FINSH = registerSoundEvent("cs_finish");

    // ---- terminal machine UI sounds (2.0.0) ----
    /** Terminal boot screen appears (right-click). */
    public static final Supplier<SoundEvent> TERMINAL_OPEN_UI = registerSoundEvent("terminal_open_ui");
    /** "Open terminal" button clicked on the boot screen. */
    public static final Supplier<SoundEvent> TERMINAL_BUTTON_OPEN = registerSoundEvent("terminal_button_open");
    /** A new offer card pops into the chat. */
    public static final Supplier<SoundEvent> TERMINAL_ITEM_POP = registerSoundEvent("terminal_item_pop");
    /** Accept / reject capsule completes its 700ms hold. */
    public static final Supplier<SoundEvent> TERMINAL_LONG_PRESS = registerSoundEvent("terminal_long_press");

    /** Eager registration during mod init (mirrors the DeferredRegister flush). */
    public static void register() {
        CS_DITA.get();
        CS_OPEN.get();
        CS_FINSH.get();
        TERMINAL_OPEN_UI.get();
        TERMINAL_BUTTON_OPEN.get();
        TERMINAL_ITEM_POP.get();
        TERMINAL_LONG_PRESS.get();
    }
}
