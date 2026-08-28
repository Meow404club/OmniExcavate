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
import cpw.mods.fml.common.eventhandler.EventBus;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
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

        // ALL TickEvent subclasses (ClientTick, RenderTick) fire on the FML bus;
        // RenderWorldLast fires on the Forge bus. Register each where its events live.
        EventBus fmlBus = FMLCommonHandler.instance()
            .bus();
        fmlBus.register(new ClientEvents());
        fmlBus.register(new InfoPanel());
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new SelectionRenderer());
        OmniExcavate.LOG.info("OmniExcavate client hooks registered (R = excavate, Shift+Wheel = mode)");
    }

    /** True while the excavate key is held; used by the HUD fade logic. */
    public static boolean isExcavateKeyDown() {
        return excavateKey != null && excavateKey.getIsKeyPressed();
    }

    /** True while the mode-cycle modifier is held; used by the HUD fade logic. */
    public static boolean isModifierKeyDown() {
        return cycleModifier != null && cycleModifier.getIsKeyPressed();
    }

    /** Sends current key state if it changed; called each client tick. */
    public static void tickKeyState() {
        boolean pressed = excavateKey.getIsKeyPressed();
        if (pressed != lastPressed) {
            lastPressed = pressed;
            OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(pressed, false));
        }
    }

    /**
     * FTB style: while holding the modifier, the wheel cycles modes. Fired from
     * Forge's MouseEvent (per raw mouse event, Forge bus). Canceling the event
     * also stops the vanilla hotbar scroll, so behavior matches FTB-Ultimine.
     */
    @SubscribeEvent
    public void onMouseScroll(net.minecraftforge.client.event.MouseEvent event) {
        // Wheel events report button=-1 with buttonstate=false (no button press).
        if (event.button != -1 || event.dwheel == 0) {
            return;
        }
        if (cycleModifier == null || !cycleModifier.getIsKeyPressed()) {
            return;
        }
        boolean next = event.dwheel > 0;
        OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(lastPressed, true));
        InfoPanel.displayMode = (InfoPanel.displayMode + (next ? 1 : -1) + 2) % 2;
        // Pop the HUD up briefly so the change is visible even without R held.
        InfoPanel.flashMode();
        // DIAG (temporary): proves the wheel event path executed end to end.
        OmniExcavate.LOG.info("DIAG wheel cycle: dwheel={} -> mode {}", event.dwheel, InfoPanel.displayMode);
        event.setCanceled(true);
    }
}
