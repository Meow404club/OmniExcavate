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
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.WorldServer;

import com.brokestar.omniexcavate.Config;
import com.brokestar.omniexcavate.OmniExcavate;
import com.brokestar.omniexcavate.network.SelectionSyncPacket;

/**
 * Server-side per-player state and selection logic. All authority lives here:
 * the client only reports key state; this class computes selections with BFS
 * from the aimed/broken block, performs breaking through standard block
 * removal (drops/XP/durability/exhaustion handled explicitly), and pushes
 * selection previews to the client every tick while the key is held.
 *
 * Anti-ghost-block design notes:
 * - No client prediction of destruction is ever relied on.
 * - After each batch we send the operator a confirmation packet covering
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
    private static final Map<UUID, Long> LAST_BREAK_MS = new HashMap<>();

    /** Active staged excavation: the blocks still to break, spread over ticks. */
    private static final Map<UUID, Deque<int[]>> ACTIVE_JOBS = new HashMap<>();

    /** Set while our own break path is running; guards against BreakEvent re-entry. */
    private static boolean breaking = false;

    private ExcavationTracker() {}

    /** True while our own break loop is executing; other handlers can consult this. */
    public static boolean isBreaking() {
        return breaking;
    }

    public static void setKeyState(EntityPlayerMP player, boolean pressed) {
        OmniExcavate.LOG.info(
            "OmniExcavate DIAG-S: server received key state " + pressed + " from " + player.getCommandSenderName());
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
        // Mode change invalidates current preview; it refreshes on next tick.
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(new ArrayList<>(), true), player);
    }

    /** Called once per server tick (from ServerTickHandler) for every player. */
    public static void serverTick(EntityPlayerMP player) {
        UUID id = player.getUniqueID();

        // Progress staged jobs: break up to blocksPerTick per tick.
        Deque<int[]> job = ACTIVE_JOBS.get(id);
        if (job != null) {
            stepJob(player, job);
            if (job.isEmpty()) {
                ACTIVE_JOBS.remove(id);
            }
        }

        if (!KEY_STATES.getOrDefault(id, false) || ACTIVE_JOBS.containsKey(id)) {
            return;
        }
        if (!player.capabilities.isCreativeMode && player.getFoodStats()
            .getFoodLevel() <= 0) {
            return;
        }

        // Live preview: recompute the selection under the crosshair every tick.
        List<int[]> selection = computeFromRaytrace(player);
        if ((previewLogCounter++ % 100) == 0) {
            OmniExcavate.LOG.info(
                "OmniExcavate DIAG-S: server tick preview, key=" + KEY_STATES.getOrDefault(id, false)
                    + ", aimedSelection="
                    + selection.size()
                    + " blocks");
        }
        pushPreview(player, selection);
    }

    private static int previewLogCounter;

    /**
     * Called from our event handler when the server confirmed a real player break.
     * Stages the matching neighborhood for staged (multi-tick) excavation.
     */
    public static void onOriginBreak(EntityPlayerMP player, int originX, int originY, int originZ, Block originBlock,
        int originMeta) {
        UUID id = player.getUniqueID();
        OmniExcavate.LOG.info(
            "OmniExcavate DIAG-S: origin break at " + originX
                + ","
                + originY
                + ","
                + originZ
                + " keyHeld="
                + KEY_STATES.getOrDefault(id, false));
        if (!KEY_STATES.getOrDefault(id, false) || breaking) {
            return;
        }
        if (!player.capabilities.isCreativeMode && player.getFoodStats()
            .getFoodLevel() <= 0) {
            return;
        }
        if (ACTIVE_JOBS.containsKey(id) || !checkCooldown(player)) {
            return;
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
        OmniExcavate.LOG
            .info("OmniExcavate DIAG-S: origin selection computed = " + selection.size() + " blocks around origin");
        if (selection.isEmpty()) {
            return;
        }

        Deque<int[]> job = new ArrayDeque<>(selection);
        ACTIVE_JOBS.put(id, job);
        stepJob(player, job);
        if (job.isEmpty()) {
            ACTIVE_JOBS.remove(id);
        }
    }

    /** Breaks up to blocksPerTick blocks, then confirms every change so far. */
    private static void stepJob(EntityPlayerMP player, Deque<int[]> job) {
        WorldServer world = (WorldServer) player.worldObj;
        List<int[]> done = new ArrayList<>();
        int budget = Config.blocksPerTick(player);
        try {
            breaking = true;
            while (budget-- > 0 && !job.isEmpty()) {
                int[] pos = job.peek();
                Block b = world.getBlock(pos[0], pos[1], pos[2]);
                int meta = world.getBlockMetadata(pos[0], pos[1], pos[2]);
                if (b.isAir(world, pos[0], pos[1], pos[2])) {
                    job.poll();
                    continue;
                }
                float hardness = b.getBlockHardness(world, pos[0], pos[1], pos[2]);
                if (!player.capabilities.isCreativeMode && (hardness < 0 || hardness > Config.maxHardness())) {
                    OmniExcavate.LOG.info(
                        "OmniExcavate DIAG-S: skip(hardness " + hardness + ") " + pos[0] + "," + pos[1] + "," + pos[2]);
                    job.poll();
                    continue;
                }
                if (!Config.ignoreTool() && !canPlayerHarvest(player, b)) {
                    OmniExcavate.LOG.info(
                        "OmniExcavate DIAG-S: skip(no harvest) " + pos[0]
                            + ","
                            + pos[1]
                            + ","
                            + pos[2]
                            + " "
                            + b.getUnlocalizedName());
                    job.poll();
                    continue;
                }

                breakOne(world, player, pos[0], pos[1], pos[2], b, meta);
                done.add(job.poll());

                ItemStack tool = player.getHeldItem();
                if (tool == null && Config.stopWhenToolBreaks()) {
                    job.clear();
                    break;
                }
                if (!player.capabilities.isCreativeMode && player.getFoodStats()
                    .getFoodLevel() <= 0) {
                    job.clear();
                    break;
                }
            }
        } finally {
            breaking = false;
        }

        if (!done.isEmpty()) {
            // Authoritative self-heal: tell the client every position we changed. Even
            // if an individual S23 update was dropped or reordered, this fixes ghosts.
            OmniExcavate.LOG.info(
                "OmniExcavate DIAG-S: staged break batch done, blocks=" + done.size() + ", remaining=" + job.size());
            sendConfirm(player, done);
            LAST_BREAK_MS.put(player.getUniqueID(), System.currentTimeMillis());
        }
    }

    private static boolean checkCooldown(EntityPlayerMP player) {
        long cooldownMs = Config.cooldownMs();
        if (cooldownMs <= 0) {
            return true;
        }
        long last = LAST_BREAK_MS.getOrDefault(player.getUniqueID(), 0L);
        return System.currentTimeMillis() - last >= cooldownMs;
    }

    /** Raytrace from the player's eyes; returns matching selection or an empty list. */
    private static List<int[]> computeFromRaytrace(EntityPlayerMP player) {
        MovingObjectPosition hit = raytrace(player);
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            if ((rayMissCounter++ % 100) == 0) {
                OmniExcavate.LOG.info("OmniExcavate DIAG-S: preview raytrace MISS (hit=" + hit + ")");
            }
            return new ArrayList<>();
        }
        WorldServer world = (WorldServer) player.worldObj;
        Block block = world.getBlock(hit.blockX, hit.blockY, hit.blockZ);
        int meta = world.getBlockMetadata(hit.blockX, hit.blockY, hit.blockZ);
        if (block.isAir(world, hit.blockX, hit.blockY, hit.blockZ)) {
            return new ArrayList<>();
        }
        List<int[]> sel = computeSelection(
            world,
            hit.blockX,
            hit.blockY,
            hit.blockZ,
            block,
            meta,
            MODES.getOrDefault(player.getUniqueID(), 0),
            Config.maxBlocks(player));
        if ((rayLogCounter++ % 100) == 0) {
            StringBuilder neighbors = new StringBuilder();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        Block nb = world.getBlock(hit.blockX + dx, hit.blockY + dy, hit.blockZ + dz);
                        if (nb == block) {
                            neighbors.append(' ')
                                .append(hit.blockX + dx)
                                .append(',')
                                .append(hit.blockY + dy)
                                .append(',')
                                .append(hit.blockZ + dz);
                        }
                    }
                }
            }
            OmniExcavate.LOG.info(
                "OmniExcavate DIAG-S: preview ray hit " + block.getUnlocalizedName()
                    + " at "
                    + hit.blockX
                    + ","
                    + hit.blockY
                    + ","
                    + hit.blockZ
                    + " -> "
                    + sel.size()
                    + " matching; same-type neighbors:"
                    + neighbors);
        }
        return sel;
    }

    private static int rayMissCounter;
    private static int rayLogCounter;

    private static MovingObjectPosition raytrace(EntityPlayerMP player) {
        double reach = player.capabilities.isCreativeMode ? 5.0D : 4.5D;
        Vec3 eye = Vec3.createVectorHelper(player.posX, player.posY + player.getEyeHeight(), player.posZ);
        Vec3 look = player.getLook(1.0F);
        Vec3 end = eye.addVector(look.xCoord * reach, look.yCoord * reach, look.zCoord * reach);
        return player.worldObj.func_147447_a(eye, end, true, false, true);
    }

    private static void pushPreview(EntityPlayerMP player, List<int[]> selection) {
        if (selection.size() > 255) {
            selection = selection.subList(0, 255);
        }
        List<long[]> data = new ArrayList<>(selection.size());
        for (int[] p : selection) {
            data.add(new long[] { p[0], p[1], p[2] });
        }
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(data, false), player);
    }

    private static void breakOne(WorldServer world, EntityPlayerMP player, int x, int y, int z, Block b, int meta) {
        boolean creative = player.capabilities.isCreativeMode;

        // Drops first (block still present so dropBlockAsItem sees correct state),
        // then remove + neighbor notifications.
        if (!creative) {
            b.dropBlockAsItemWithChance(world, x, y, z, meta, 1.0F, 0);
            player.addExhaustion(Config.exhaustionPerBlock());
            Config.takeXpCost(player, 1);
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

    private static boolean canPlayerHarvest(EntityPlayerMP player, Block b) {
        return player.canHarvestBlock(b);
    }

    private static void sendConfirm(EntityPlayerMP player, List<int[]> done) {
        List<long[]> data = new ArrayList<>(done.size());
        for (int[] p : done) {
            data.add(new long[] { p[0], p[1], p[2] });
        }
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(data, true), player);
    }

    /**
     * Computes the blocks to excavate for the origin at (ox, oy, oz). Mode 0:
     * full vein flood fill. Mode 1: tunnel - a 3-wide column through the
     * matching blocks along the horizontal axis the player faces.
     */
    private static List<int[]> computeSelection(WorldServer world, int ox, int oy, int oz, Block origin, int originMeta,
        int mode, int limit) {
        List<int[]> result = new ArrayList<>();
        if (limit <= 0) {
            return result;
        }

        if (mode == 1) {
            return computeTunnel(world, ox, oy, oz, origin, originMeta, limit);
        }

        Set<Long> seen = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        enqueue(queue, seen, ox, oy, oz, world, origin, originMeta, ox, oy, oz);
        // Origin itself is already broken/aimed; the queue holds it, and we keep it
        // out of the result: the caller either already broke it (origin break) or
        // only previews (breaking it is vanilla's job).
        while (!queue.isEmpty() && result.size() < limit) {
            int[] cur = queue.poll();
            if (cur[0] == ox && cur[1] == oy && cur[2] == oz) {
                continue;
            }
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
                            originMeta,
                            ox,
                            oy,
                            oz);
                    }
                }
            }
        }
        return result;
    }

    private static List<int[]> computeTunnel(WorldServer world, int ox, int oy, int oz, Block origin, int originMeta,
        int limit) {
        List<int[]> result = new ArrayList<>();
        // 3x3 cross-section swept along each horizontal axis, both directions,
        // collecting matching cells up to the limit.
        int[][] axes = { { 1, 0, 0 }, { -1, 0, 0 }, { 0, 0, 1 }, { 0, 0, -1 } };
        Set<Long> seen = new HashSet<>();
        for (int[] axis : axes) {
            for (int step = 0; step < Config.tunnelDepth() && result.size() < limit; step++) {
                int cx = ox + axis[0] * step;
                int cy = oy;
                int cz = oz + axis[2] * step;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int x = cx + dx;
                            int y = cy + dy;
                            int z = cz + dz;
                            if (axis[0] != 0 && dz != 0) {
                                continue; // keep cross-section perpendicular to X axis
                            }
                            if (axis[2] != 0 && dx != 0) {
                                continue; // keep cross-section perpendicular to Z axis
                            }
                            if (step == 0 && x == ox && y == oy && z == oz) {
                                continue; // origin handled by vanilla
                            }
                            long key = pack(x, y, z);
                            if (!seen.add(key)) {
                                continue;
                            }
                            double distSq = square(x - ox) + square(y - oy) + square(z - oz);
                            if (distSq > Config.maxRangeSq()) {
                                continue;
                            }
                            if (!matches(world, x, y, z, origin, originMeta)) {
                                continue;
                            }
                            result.add(new int[] { x, y, z });
                            if (result.size() >= limit) {
                                return result;
                            }
                        }
                    }
                }
            }
        }
        return result;
    }

    private static boolean enqueue(Deque<int[]> queue, Set<Long> seen, int x, int y, int z, WorldServer world,
        Block origin, int originMeta, int ox, int oy, int oz) {
        long packed = pack(x, y, z);
        if (!seen.add(packed)) {
            return false;
        }
        double distSq = square(x - ox) + square(y - oy) + square(z - oz);
        if (distSq > Config.maxRangeSq()) {
            return false;
        }
        if (!matches(world, x, y, z, origin, originMeta)) {
            return false;
        }
        queue.add(new int[] { x, y, z });
        return true;
    }

    private static boolean matches(WorldServer world, int x, int y, int z, Block origin, int originMeta) {
        Block b = world.getBlock(x, y, z);
        if (b != origin) {
            return false;
        }
        if (isBlacklisted(b)) {
            return false;
        }
        if (!Config.matchSubtypes()) {
            int m = world.getBlockMetadata(x, y, z);
            return originMeta < 0 || m == originMeta;
        }
        return true;
    }

    private static boolean isBlacklisted(Block b) {
        String name = Block.blockRegistry.getNameForObject(b);
        return name != null && Config.isBlockBlacklisted(name);
    }

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) (y & 0xFFF);
    }

    private static double square(int v) {
        return (double) v * v;
    }

    /** Removes per-player state (used on logout to avoid leaks). */
    public static void clearPlayer(UUID id) {
        KEY_STATES.remove(id);
        MODES.remove(id);
        ACTIVE_JOBS.remove(id);
        LAST_BREAK_MS.remove(id);
    }
}
