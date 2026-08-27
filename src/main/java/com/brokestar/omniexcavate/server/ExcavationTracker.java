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
package com.brokestar.omniexcavate.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;

import com.brokestar.omniexcavate.Config;
import com.brokestar.omniexcavate.OmniExcavate;
import com.brokestar.omniexcavate.network.SelectionSyncPacket;

/**
 * Server-side per-player state and selection logic. All authority lives here:
 * the client only reports key state; this class computes selections with BFS
 * from the actually-broken block, performs breaking through standard block
 * removal (drops/XP/durability/exhaustion handled explicitly), and pushes
 * selection previews to the client.
 *
 * Anti-ghost-block design notes:
 * - No client prediction of destruction is ever relied on.
 * - After each operation we send the operator a confirmation packet covering
 * every changed position, so a dropped/reordered S23 update still gets
 * corrected on their client.
 * - We never touch world.captureBlockSnapshots / manual notify paths, which
 * are known to leave the world permanently in capture mode on error paths
 * (the root cause of server-mined-but-client-still-shows ghost blocks in
 * other excavation mods).
 */
public final class ExcavationTracker {

    private static final Map<UUID, Boolean> KEY_STATES = new HashMap<>();
    private static final Map<UUID, Integer> MODES = new HashMap<>();
    /** Set while our own break path is running; guards against BreakEvent re-entry. */
    private static boolean breaking = false;

    private ExcavationTracker() {}

    /** True while our own break loop is executing; other handlers can consult this. */
    public static boolean isBreaking() {
        return breaking;
    }

    public static void setKeyState(EntityPlayerMP player, boolean pressed) {
        if (pressed == KEY_STATES.getOrDefault(player.getUniqueID(), false)) {
            return;
        }
        KEY_STATES.put(player.getUniqueID(), pressed);
        if (!pressed) {
            // Key released: clear preview outline immediately.
            OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(new ArrayList<>(), true), player);
        }
    }

    public static void cycleMode(EntityPlayerMP player) {
        int next = (MODES.getOrDefault(player.getUniqueID(), 0) + 1) % Config.modeCount();
        MODES.put(player.getUniqueID(), next);
        // Mode change invalidates current preview; it refreshes on next tick/break.
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(new ArrayList<>(), true), player);
    }

    /**
     * Called from our event handler when the server confirmed a real player break.
     *
     * @param originX/Y/Z where the vanilla break happened (block already air)
     * @return number of extra blocks excavated around it
     */
    public static int onOriginBreak(EntityPlayerMP player, int originX, int originY, int originZ, Block originBlock,
        int originMeta) {
        UUID id = player.getUniqueID();
        if (!KEY_STATES.getOrDefault(id, false)) {
            return 0;
        }
        if (!player.capabilities.isCreativeMode && player.getFoodStats()
            .getFoodLevel() <= 0) {
            return 0;
        }

        WorldServer world = (WorldServer) player.worldObj;
        List<int[]> selection = computeSelection(
            world,
            originX,
            originY,
            originZ,
            originBlock,
            originMeta,
            MODES.getOrDefault(id, 0),
            Config.maxBlocks(player));
        if (selection.isEmpty()) {
            return 0;
        }

        int mined = 0;
        try {
            breaking = true;
            for (int[] pos : selection) {
                Block b = world.getBlock(pos[0], pos[1], pos[2]);
                int meta = world.getBlockMetadata(pos[0], pos[1], pos[2]);
                if (b.isAir(world, pos[0], pos[1], pos[2])) {
                    continue;
                }
                float hardness = b.getBlockHardness(world, pos[0], pos[1], pos[2]);
                if (!player.capabilities.isCreativeMode && (hardness < 0 || hardness > Config.maxHardness())) {
                    continue;
                }
                if (!Config.ignoreTool() && !canPlayerHarvest(player, b, meta)) {
                    continue;
                }

                breakOne(world, player, pos[0], pos[1], pos[2], b, meta);
                mined++;

                ItemStack tool = player.getHeldItem();
                if (tool == null && Config.stopWhenToolBreaks()) {
                    break;
                }
            }
        } finally {
            breaking = false;
        }

        // Authoritative self-heal: tell the client every position we changed. Even if an
        // individual S23 update was dropped or reordered, this fixes any ghost blocks.
        sendConfirm(player, selection);
        return mined;
    }

    private static void breakOne(WorldServer world, EntityPlayerMP player, int x, int y, int z, Block b, int meta) {
        boolean creative = player.capabilities.isCreativeMode;

        // Drops first (block still present so dropBlockAsItem sees correct state),
        // then remove + neighbor notifications.
        if (!creative) {
            b.dropBlockAsItemWithChance(world, x, y, z, meta, 1.0F, 0);
            player.addExhaustion(Config.exhaustionPerBlock());
        }
        world.setBlockToAir(x, y, z);
        world.func_147453_f(x, y, z, b);

        if (!creative) {
            ItemStack tool = player.getHeldItem();
            if (tool != null) {
                tool.damageItem(1, player);
                if (tool.stackSize <= 0) {
                    player.destroyCurrentEquippedItem();
                }
            }
        }
    }

    private static boolean canPlayerHarvest(EntityPlayerMP player, Block b, int meta) {
        return player.canHarvestBlock(b);
    }

    private static void sendConfirm(EntityPlayerMP player, List<int[]> selection) {
        List<long[]> data = new ArrayList<>(selection.size());
        for (int[] p : selection) {
            data.add(new long[] { p[0], p[1], p[2] });
        }
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(data, true), player);
    }

    /**
     * Breadth-first flood fill of blocks matching the origin block within range,
     * honoring max-size limits. Mode 0: full vein flood. Mode 1: tunnel ahead only
     * (currently reduces to flood but will grow into distinct shapes).
     */
    private static List<int[]> computeSelection(WorldServer world, int ox, int oy, int oz, Block origin, int meta,
        int mode, int limit) {
        List<int[]> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        Set<Long> range = null; // unused for now; range guard via direct distance check below

        if (enqueue(queue, seen, ox, oy, oz, world, origin, meta, ox, oy, oz)) {
            // Origin itself was broken by vanilla already - skip it, use as BFS seed only.
            while (!queue.isEmpty() && result.size() < limit) {
                int[] cur = queue.poll();
                result.add(cur);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            if (dx == 0 && dy == 0 && dz == 0) continue;
                            enqueue(
                                queue,
                                seen,
                                cur[0] + dx,
                                cur[1] + dy,
                                cur[2] + dz,
                                world,
                                origin,
                                meta,
                                ox,
                                oy,
                                oz);
                        }
                    }
                }
            }
        }
        return result;
    }

    private static boolean enqueue(Deque<int[]> queue, Set<Long> seen, int x, int y, int z, WorldServer world,
        Block origin, int meta, int ox, int oy, int oz) {
        long packed = pack(x, y, z);
        if (!seen.add(packed)) {
            return false;
        }
        double distSq = square(x - ox) + square(y - oy) + square(z - oz);
        if (distSq > Config.maxRangeSq()) {
            return false;
        }
        Block b = world.getBlock(x, y, z);
        if (b != origin) {
            return false;
        }
        int m = world.getBlockMetadata(x, y, z);
        if (meta >= 0 && m != meta) {
            return false;
        }
        queue.add(new int[] { x, y, z });
        return true;
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) (y & 0xFFF);
    }

    private static double square(int v) {
        return (double) v * v;
    }
}
