package com.reclizer.csgobox.forge_1_18_2.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.reclizer.csgobox.forge_1_18_2.event.FirstPersonInspectHandler;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;

/**
 * Transparent full-screen lock shown while the first-person inspect plays.
 *
 * <p>It renders nothing, so the 3D world and the player's first-person gun
 * (with the native TACZ inspect animation) stay fully visible. Because a
 * {@link Screen} is open, vanilla swallows all keyboard/mouse input — the
 * player cannot move, jump, open inventory or shoot. The only escape hatch is
 * Esc, which ends the inspect session immediately and returns to the look
 * screen (see {@link FirstPersonInspectHandler#requestFinish()}).
 */
public class FirstPersonInspectScreen extends Screen {
    /** True for self-driven hand-inspect sessions: a click anywhere ends
     *  the inspect early (TACZ sessions keep swallowing clicks — there is no
     *  meaningful way to interrupt their native animation). */
    private final boolean handDriven;

    public FirstPersonInspectScreen() {
        this(false);
    }

    public FirstPersonInspectScreen(boolean handDriven) {
        super(new TextComponent("first_person_inspect"));
        this.handDriven = handDriven;
    }

    @Override
    public void render(PoseStack pose, int mouseX, int mouseY, float partialTicks) {
        // No background, no widgets: the first-person view shows through.
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == InputConstants.KEY_ESCAPE) {
            FirstPersonInspectHandler.requestFinish();
            // Belt-and-braces: requestFinish is a no-op once the session has
            // aborted, and this transparent screen would then keep eating all
            // input with the HUD hidden (the 2026-11-23 freeze trap). Never
            // let it stay as the active screen.
            if (this.minecraft != null && this.minecraft.screen == this) {
                this.minecraft.setScreen(null);
            }
            return true;
        }
        // Swallow every other key so the player can't act during the inspect.
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.handDriven) {
            FirstPersonInspectHandler.requestFinish();
            // requestFinish is a no-op once the session is gone; never let
            // this screen linger as the active screen (the freeze trap).
            if (this.minecraft != null && this.minecraft.screen == this) {
                this.minecraft.setScreen(null);
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        // Keep the game ticking so the TACZ inspect animation advances.
        return false;
    }

    @Override
    public void onClose() {
        // Belt-and-braces: if the screen is closed through any other path,
        // end the inspect session instead of silently dropping the player
        // mid-animation.
        FirstPersonInspectHandler.requestFinish();
    }
}