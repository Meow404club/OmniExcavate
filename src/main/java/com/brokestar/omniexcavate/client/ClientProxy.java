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

import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Keyboard;

import com.brokestar.omniexcavate.Config;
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
    /** Press to cycle the excavation mode (server-authoritative, HUD flashes). */
    public static KeyBinding cycleModeKey;
    private static boolean lastPressed = false;

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        excavateKey = new KeyBinding("key.omniexcavate.excavate", Keyboard.KEY_R, "key.categories.omniexcavate");
        cycleModeKey = new KeyBinding("key.omniexcavate.cycleMode", Keyboard.KEY_V, "key.categories.omniexcavate");
        ClientRegistry.registerKeyBinding(excavateKey);
        ClientRegistry.registerKeyBinding(cycleModeKey);

        // ALL TickEvent subclasses (ClientTick, RenderTick) fire on the FML bus;
        // RenderWorldLast fires on the Forge bus. Register each where its events live.
        EventBus fmlBus = FMLCommonHandler.instance()
            .bus();
        fmlBus.register(new ClientEvents());
        fmlBus.register(new InfoPanel());
        MinecraftForge.EVENT_BUS.register(new SelectionRenderer());
        OmniExcavate.LOG.info("OmniExcavate client hooks registered (R = excavate, V = cycle mode)");
    }

    /** True while the excavate key is held; used by the HUD fade logic. */
    public static boolean isExcavateKeyDown() {
        return excavateKey != null && excavateKey.getIsKeyPressed();
    }

    /** Sends current key state if it changed and dispatches mode-cycle presses. */
    public static void tickKeyState() {
        boolean pressed = excavateKey.getIsKeyPressed();
        if (pressed != lastPressed) {
            lastPressed = pressed;
            OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(pressed, false));
        }
        while (cycleModeKey.isPressed()) {
            // The server is authoritative: it cycles its own mode counter and
            // echoes the new index back through SelectionSyncPacket. The local
            // nudge just makes the HUD feel instant.
            OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(lastPressed, true));
            int modeCount = Config.modeCount();
            InfoPanel.setDisplayMode((InfoPanel.displayMode + 1) % modeCount);
            InfoPanel.flashMode();
        }
    }
}
