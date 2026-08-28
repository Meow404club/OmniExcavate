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

import com.brokestar.omniexcavate.OmniExcavate;
import com.brokestar.omniexcavate.network.KeyStatePacket;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ClientProxy extends com.brokestar.omniexcavate.CommonProxy {

    public static KeyBinding excavateKey;
    public static KeyBinding cycleModeKey;
    private static boolean lastPressed = false;

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        excavateKey = new KeyBinding("key.omniexcavate.excavate", Keyboard.KEY_R, "key.categories.omniexcavate");
        cycleModeKey = new KeyBinding("key.omniexcavate.cycleMode", Keyboard.KEY_Y, "key.categories.omniexcavate");
        ClientRegistry.registerKeyBinding(excavateKey);
        ClientRegistry.registerKeyBinding(cycleModeKey);

        // TickEvent.* fires on the FML bus, not the Forge bus; RenderWorldLast
        // fires on the Forge bus. Register each handler where its events live.
        FMLCommonHandler.instance()
            .bus()
            .register(new ClientEvents());
        MinecraftForge.EVENT_BUS.register(new SelectionRenderer());
        OmniExcavate.LOG.info("OmniExcavate client hooks registered (keys R/Y)");
    }

    /** Sends current key state if it changed; called each client tick. */
    public static void tickKeyState() {
        boolean pressed = excavateKey.getIsKeyPressed();
        if (pressed != lastPressed) {
            lastPressed = pressed;
            OmniExcavate.LOG.info("OmniExcavate DIAG: key state changed -> " + pressed + ", sending packet");
            OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(pressed, false));
        }
        if (cycleModeKey.isPressed()) {
            OmniExcavate.LOG.info("OmniExcavate DIAG: cycle key pressed, sending packet");
            OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(lastPressed, true));
        }
    }
}
