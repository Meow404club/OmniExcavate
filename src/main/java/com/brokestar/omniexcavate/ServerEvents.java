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
package com.brokestar.omniexcavate;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.BlockEvent;

import com.brokestar.omniexcavate.server.ExcavationTracker;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * Server-side event wiring. When a real player break arrives and the excavate
 * key is held, we let vanilla finish this one block normally (its drops/XP/
 * durability behave exactly like manual mining) and then synchronously
 * excavate the matching neighborhood through {@link ExcavationTracker}.
 */
public class ServerEvents {

    public void register() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.world.isRemote || event.isCanceled()) {
            return;
        }
        // Our own break loop calls setBlockToAir directly (no BreakEvent), but other
        // mods' fake players must never trigger excavation either.
        if (!(event.getPlayer() instanceof EntityPlayerMP)) {
            return;
        }
        if (ExcavationTracker.isBreaking()) {
            return;
        }
        EntityPlayerMP player = (EntityPlayerMP) event.getPlayer();
        // Fake players have no managed slot count sanity; simplest reliable check:
        // they are instances of Forge's FakePlayer which overrides getUniqueID with a
        // fixed one per mod - exact detection below via class name avoids hard dep.
        if (isFakePlayer(player)) {
            return;
        }
        ExcavationTracker.onOriginBreak(player, event.x, event.y, event.z, event.block, event.blockMetadata);
    }

    private static boolean isFakePlayer(EntityPlayerMP player) {
        for (Class<?> c = player.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            if (c.getSimpleName()
                .equals("FakePlayer")
                || c.getSimpleName()
                    .startsWith("FakePlayer_")) {
                return true;
            }
        }
        return false;
    }
}
