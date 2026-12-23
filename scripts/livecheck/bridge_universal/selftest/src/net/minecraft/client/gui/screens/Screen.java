package net.minecraft.client.gui.screens;

import net.minecraft.client.Minecraft;

/** Fake Screen base: only the members the bridge touches. */
public abstract class Screen {
    public int width = 854;
    public int height = 480;

    public Object getTitle() {
        return "Fake Screen";
    }

    public void onClose() {
        if (Minecraft.instance != null) {
            Minecraft.instance.screen = null;
        }
    }
}
