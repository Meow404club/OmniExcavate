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

import com.brokestar.omniexcavate.OmniExcavate;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

public class ClientEvents {

    private int tickCounter;
    private boolean loggedOnce;

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        // DIAGNOSTIC BUILD: unconditional first-tick log proves whether this
        // handler is ever invoked, independent of phase/player/network guards.
        if (!loggedOnce) {
            loggedOnce = true;
            OmniExcavate.LOG.info("OmniExcavate DIAG: first ClientTickEvent received, phase=" + event.phase);
        }
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || OmniExcavate.NETWORK == null) {
            return;
        }
        if ((++tickCounter % 200) == 0) {
            OmniExcavate.LOG
                .info("OmniExcavate DIAG: tick alive, key pressed=" + ClientProxy.excavateKey.getIsKeyPressed());
        }
        ClientProxy.tickKeyState();
    }
}
