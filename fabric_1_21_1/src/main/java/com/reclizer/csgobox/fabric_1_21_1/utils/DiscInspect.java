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
 * Music-disc inspect (2026-11-22): the look screen's inspect toolbar button
 * doubles as the music switch for records — click to play the disc's song,
 * click again to stop, and closing the screen always stops playback.
 *
 * <p>Playback uses the jukebox's own {@link SimpleSoundInstance#forJukeboxSong}
 * factory (RECORDS sound source, so the record volume slider applies) anchored
 * at the player's feet — the player stands still while the screen is up, which
 * plays at full volume. Stopping targets only our instance via
 * {@link SoundManager#stop(SoundInstance)}, leaving real jukeboxes alone.
 * {@link SoundManager#isActive(SoundInstance)} drops to false once a record
 * finishes on its own, so the next click restarts it instead of needing a
 * double click. Records are data-driven since 1.21 (no RecordItem class):
 * JukeboxSong.fromStack covers vanilla discs, modded discs and any item
 * carrying the jukebox-playable component. Third-party items ride the
 * inspect-audio SPI ({@link CsboxInspectAudioAPI}) and its zero-code JSON
 * declarations ({@code assets/&lt;modid&gt;/csgobox_inspect_audio/*.json}, see
 * {@link CsboxInspectAudioManager}), both resolving before the jukebox
 * registry.</p>
 */
public final class DiscInspect {

    private DiscInspect() {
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

    /** Inspect-button toggle: true = now playing. */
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
        if (!isAudioItem(stack) || mc.player == null) {
            return false;
        }
        SoundEvent sound = CsboxInspectAudioAPI.firstSound(stack);
        if (sound == null) {
            sound = CsboxInspectAudioManager.firstDeclaredSound(stack);
        }
        if (sound == null) {
            sound = jukeboxSound(stack);
        }
        if (sound == null) {
            return false;
        }
        SimpleSoundInstance instance = SimpleSoundInstance.forJukeboxSong(sound, mc.player.position());
        mc.getSoundManager().play(instance);
        playing = instance;
        return true;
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

    /** Green underline state for the inspect button: lit only while the
     *  record is actually (or still) playing. */
    public static boolean isPlaying() {
        return playing != null && Minecraft.getInstance().getSoundManager().isActive(playing);
    }
}
