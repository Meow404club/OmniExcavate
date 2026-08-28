/*
 * OmniExcavate - a GPL-3.0 original mod bringing server-authoritative
 * vein mining to Minecraft 1.7.10.
 * Copyright (C) 2026 brokestar233
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 */
package com.brokestar.omniexcavate.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.brokestar.omniexcavate.OmniExcavate;
import com.brokestar.omniexcavate.network.KeyStatePacket;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.eventhandler.EventBus;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ClientProxy extends com.brokestar.omniexcavate.CommonProxy {

    public static KeyBinding excavateKey;
    /** Modifier held while scrolling to cycle modes (FTB style); default Left Shift. */
    public static KeyBinding cycleModifier;
    private static boolean lastPressed = false;

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        excavateKey = new KeyBinding("key.omniexcavate.excavate", Keyboard.KEY_R, "key.categories.omniexcavate");
        cycleModifier = new KeyBinding(
            "key.omniexcavate.cycleModifier",
            Keyboard.KEY_LSHIFT,
            "key.categories.omniexcavate");
        ClientRegistry.registerKeyBinding(excavateKey);
        ClientRegistry.registerKeyBinding(cycleModifier);

        // TickEvent.* fires on the FML bus, not the Forge bus; RenderWorldLast and
        // RenderGameOverlay fire on the Forge bus. Register each where its events live.
        EventBus fmlBus = FMLCommonHandler.instance()
            .bus();
        fmlBus.register(new ClientEvents());
        MinecraftForge.EVENT_BUS.register(new SelectionRenderer());
        MinecraftForge.EVENT_BUS.register(new InfoPanel());
        OmniExcavate.LOG.info("OmniExcavate client hooks registered (R = excavate, Shift+Wheel = mode)");
    }

    /** True while the excavate key is held; used by the HUD fade logic. */
    public static boolean isExcavateKeyDown() {
        return excavateKey != null && excavateKey.getIsKeyPressed();
    }

    /** Sends current key state if it changed; called each client tick. */
    public static void tickKeyState() {
        boolean pressed = excavateKey.getIsKeyPressed();
        if (pressed != lastPressed) {
            lastPressed = pressed;
            OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(pressed, false));
        }
        pollScrollForMode();
    }

    /** FTB style: while holding the modifier, the wheel cycles modes. */
    private static void pollScrollForMode() {
        if (!cycleModifier.getIsKeyPressed() || !Mouse.hasWheel()) {
            return;
        }
        int wheel = Mouse.getDWheel();
        if (wheel == 0) {
            return;
        }
        boolean next = wheel > 0;
        OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(lastPressed, true));
        // Preview will refresh from server; locally nudge the panel mode indicator.
        InfoPanel.setDisplayMode((InfoPanel.displayMode + (next ? 1 : -1) + 2) % 2);
        // Consume remaining wheel delta so it doesn't hotbar-switch.
        while (Mouse.getDWheel() != 0) {
            // drain
        }
    }

    /** Suppresses hotbar switching while the mode modifier is held. */
    public static boolean shouldSuppressHotbarScroll() {
        return cycleModifier.getIsKeyPressed();
    }

    /** Client tick hook for wheel draining outside of tickKeyState ordering. */
    public static void preClientTick(Minecraft mc) {}
}
