package com.reclizer.csgobox.fabric_1_21_1.utils;

import com.reclizer.csgobox.api.audio.CsboxInspectAudioAPI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxSong;

/**
 * Inspect audio: when a look screen opens on an audio item — or a browse
 * switch lands on one — its sound plays once and stops when the screen goes
 * away. Playback rides the jukebox's record sound path (RECORDS sound
 * source, so the record volume slider applies), anchored at the player's
 * feet — the player stands still while the screen is up, which plays at
 * full volume. Stopping targets only our instance via
 * {@link SoundManager#stop(SoundInstance)}, leaving real jukeboxes alone.
 * Third-party items ride the inspect-audio SPI ({@link CsboxInspectAudioAPI})
 * and its zero-code JSON declarations
 * ({@code assets/&lt;modid&gt;/csgobox_inspect_audio/*.json}, see
 * {@link CsboxInspectAudioManager}), both resolving before the vanilla
 * record path.
 */
public final class InspectAudio {

    private InspectAudio() {
    }

    /** The instance currently playing for the inspect flow (null = silent). */
    private static SoundInstance playing;

    /** Whether the item plays audio through the inspect path: a registered
     *  inspect-audio provider first, then a JSON declaration, then the
     *  data-driven jukebox song registry. */
    public static boolean isAudioItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return CsboxInspectAudioAPI.firstSound(stack) != null
                || CsboxInspectAudioManager.firstDeclaredSound(stack) != null
                || jukeboxSound(stack) != null;
    }

    /** Plays this item's inspect audio once: a registered inspect-audio
     *  provider first, then a JSON declaration, then the vanilla record
     *  path. Silent no-op when the item has none; the caller stops any
     *  still-playing instance first (screen open / browse switch do).
     *  The former inspect-button toggle is gone: playback follows the
     *  screen lifecycle instead of a click cycle. */
    public static void play(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (!isAudioItem(stack) || mc.player == null) {
            return;
        }
        SoundEvent sound = CsboxInspectAudioAPI.firstSound(stack);
        if (sound == null) {
            sound = CsboxInspectAudioManager.firstDeclaredSound(stack);
        }
        if (sound == null) {
            sound = jukeboxSound(stack);
        }
        if (sound == null) {
            return;
        }
        SimpleSoundInstance instance = SimpleSoundInstance.forJukeboxSong(sound, mc.player.position());
        mc.getSoundManager().play(instance);
        playing = instance;
    }

    /** The jukebox song's sound for this stack, through the data-driven
     *  registry. 1.21.1's fromStack resolves against a HolderLookup.Provider
     *  — the client level's registry access; null (and silent) outside a
     *  world, where no disc can be inspected. */
    private static SoundEvent jukeboxSound(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        return JukeboxSong.fromStack(mc.level.registryAccess(), stack)
                .map(song -> song.value().soundEvent().value()).orElse(null);
    }

    /** Screen teardown (removed()): stop our instance; idempotent. */
    public static void stop() {
        if (playing == null) {
            return;
        }
        Minecraft.getInstance().getSoundManager().stop(playing);
        playing = null;
    }

    /** Inspect-button toggle: true = now playing. Stops the current record
     *  when it is still audible, replays one that already finished on its
     *  own, and starts the item's audio when nothing is playing. */
    public static boolean toggle(ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (playing != null) {
            if (mc.getSoundManager().isActive(playing)) {
                mc.getSoundManager().stop(playing);
                playing = null;
                return false;
            }
            playing = null; // finished on its own: fall through and replay.
        }
        play(stack);
        return playing != null;
    }

    /** Green underline state for the inspect button: lit only while the
     *  record is actually (or still) playing. */
    public static boolean isPlaying() {
        return playing != null && Minecraft.getInstance().getSoundManager().isActive(playing);
    }

}
