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

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.item.EntityXPOrb;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.world.BlockEvent;

import com.brokestar.omniexcavate.server.ExcavationTracker;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Server-side event wiring. When a real player break arrives and the excavate
 * key is held, we let vanilla finish this one block normally (its drops/XP/
 * durability behave exactly like manual mining) and then stage the matching
 * neighborhood for excavation through {@link ExcavationTracker}.
 *
 * The FML bus carries the tick/player events; the Forge bus carries block
 * events, so this class registers on both.
 */
public class ServerEvents {

    public void register() {
        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance()
            .bus()
            .register(this);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        for (Object o : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            ExcavationTracker.serverTick((EntityPlayerMP) o);
        }
    }

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.player instanceof EntityPlayerMP) {
            ExcavationTracker.clearPlayer(((EntityPlayerMP) event.player).getUniqueID());
        }
    }

    /**
     * Drop aggregation: while our break loop is running, capture every item
     * drop (and XP orb) before it enters the world; the tracker respawns them
     * at the operator's feet when the operation finishes.
     */
    @SubscribeEvent
    public void onEntityJoinWorld(EntityJoinWorldEvent event) {
        if (event.world.isRemote || !Config.collectDropsToPlayer()) {
            return;
        }
        if (!ExcavationTracker.isBreaking()) {
            return;
        }
        if (event.entity instanceof EntityItem || event.entity instanceof EntityXPOrb) {
            event.setCanceled(true);
            ExcavationTracker.collectDrop(event.entity);
        }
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
        if (Config.isToolBlacklisted(toolName(player))) {
            return;
        }
        ExcavationTracker.onOriginBreak(player, event.x, event.y, event.z, event.block, event.blockMetadata);
    }

    private static String toolName(EntityPlayerMP player) {
        ItemStack stack = player.getHeldItem();
        if (stack == null) {
            return "";
        }
        return String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem()));
    }

    private static boolean isFakePlayer(EntityPlayerMP player) {
        for (Class<?> c = player.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            String simple = c.getSimpleName();
            if (simple.equals("FakePlayer") || simple.startsWith("FakePlayer_")) {
                return true;
            }
        }
        return false;
    }
}
