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
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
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

    /**
     * Item/XP entities captured while the break loop runs (drop aggregation).
     * They are respawned at the operator's feet once the operation finishes.
     */
    private static final List<Entity> COLLECTED_DROPS = new ArrayList<>();

    /** Set while our own break path is running; guards against BreakEvent re-entry. */
    private static boolean breaking = false;

    /** Whether the current job started with a tool in hand (tool-break stop only then). */
    private static final Map<UUID, Boolean> JOB_HAD_TOOL = new HashMap<>();

    private ExcavationTracker() {}

    /** True while our own break loop is executing; other handlers can consult this. */
    public static boolean isBreaking() {
        return breaking;
    }

    public static void setKeyState(EntityPlayerMP player, boolean pressed) {
        UUID id = player.getUniqueID();
        if (pressed == KEY_STATES.getOrDefault(id, false)) {
            return;
        }
        KEY_STATES.put(id, pressed);
        if (!pressed) {
            // Key released: clear preview outline immediately.
            OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(new ArrayList<>(), true, currentMode(id)), player);
        }
    }

    public static int cycleMode(EntityPlayerMP player) {
        UUID id = player.getUniqueID();
        int next = (currentMode(id) + 1) % Config.modeCount();
        MODES.put(id, next);
        // Mode change invalidates current preview; it refreshes on next tick.
        // The packet also carries the new mode so the client HUD syncs back.
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(new ArrayList<>(), true, next), player);
        return next;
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
        pushPreview(player, selection);
    }

    /**
     * Called from our event handler when the server confirmed a real player break.
     * Stages the matching neighborhood for staged (multi-tick) excavation.
     */
    public static void onOriginBreak(EntityPlayerMP player, int originX, int originY, int originZ, Block originBlock,
        int originMeta) {
        UUID id = player.getUniqueID();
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
            Config.maxBlocks(player),
            player);
        if (selection.isEmpty()) {
            return;
        }

        Deque<int[]> job = new ArrayDeque<>(selection);
        JOB_HAD_TOOL.put(id, player.getHeldItem() != null);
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
                    job.poll();
                    continue;
                }
                boolean bareHand = player.getHeldItem() == null;
                if (!Config.ignoreTool() && !(bareHand && Config.emptyHandCanChain())
                    && !canPlayerHarvest(player, b, meta)) {
                    job.poll();
                    continue;
                }

                if (breakOne(world, player, pos[0], pos[1], pos[2], b, meta)) {
                    done.add(job.poll());
                } else {
                    job.poll();
                }

                ItemStack tool = player.getHeldItem();
                // Only a job that started WITH a tool can have it break mid-way;
                // a bare hand (emptyHandCanChain) must not read as a broken tool.
                if (tool == null && Config.stopWhenToolBreaks()
                    && JOB_HAD_TOOL.getOrDefault(player.getUniqueID(), false)) {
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
            sendConfirm(player, done);
            LAST_BREAK_MS.put(player.getUniqueID(), System.currentTimeMillis());
        }

        if (job.isEmpty()) {
            spawnCollectedDrops(player);
        }
    }

    /**
     * Drop aggregation: entities captured while our break loop ran are
     * respawned at the operator's feet, one block up (above-floor spawn
     * avoids 1.7.10 items clipping into blocks), with zero motion so the
     * pickup is instant.
     */
    private static void spawnCollectedDrops(EntityPlayerMP player) {
        if (COLLECTED_DROPS.isEmpty()) {
            return;
        }
        WorldServer world = (WorldServer) player.worldObj;
        for (Entity e : COLLECTED_DROPS) {
            e.setPosition(player.posX, player.posY + 1.0D, player.posZ);
            e.motionX = 0.0D;
            e.motionY = 0.0D;
            e.motionZ = 0.0D;
            world.spawnEntityInWorld(e);
        }
        COLLECTED_DROPS.clear();
    }

    /** Called from the EntityJoinWorldEvent hook for canceled drop entities. */
    public static void collectDrop(Entity entity) {
        COLLECTED_DROPS.add(entity);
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
            Config.maxBlocks(player),
            player);
        return sel;
    }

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
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(data, false, currentMode(player.getUniqueID())), player);
    }

    /**
     * Breaks one block through the vanilla-parity harvest flow (mirrors
     * ItemInWorldManager.tryHarvestBlock's harvest branch). Modded blocks hook
     * these exact methods for their own behavior: TFC ores drop from their
     * tile entity inside removedByPlayer, GT6 ores drop via their
     * IMTE_GetDrops hook inside harvestBlock, and Forge sets the harvesters
     * ThreadLocal inside harvestBlock so GT5U/GT6 silk touch and fortune
     * apply. The previous dropBlockAsItemWithChance shortcut bypassed all of
     * that (wrong drops on GT6). Returns false when the block refused to be
     * removed; the caller must not count it as done.
     */
    private static boolean breakOne(WorldServer world, EntityPlayerMP player, int x, int y, int z, Block b, int meta) {
        boolean creative = player.capabilities.isCreativeMode;

        b.onBlockHarvested(world, x, y, z, meta, player);
        boolean removed = b.removedByPlayer(world, player, x, y, z, true);
        if (removed) {
            b.onBlockDestroyedByPlayer(world, x, y, z, meta);
            if (!creative) {
                b.harvestBlock(world, player, x, y, z, meta);
                int fortune = EnchantmentHelper.getFortuneModifier(player);
                b.dropXpOnBlockBreak(world, x, y, z, b.getExpDrop(world, meta, fortune));
                player.addExhaustion(Config.exhaustionPerBlock());
                Config.takeXpCost(player, 1);
                ItemStack tool = player.getHeldItem();
                if (tool != null) {
                    tool.damageItem(1, player);
                    if (tool.stackSize <= 0) {
                        player.destroyCurrentEquippedItem();
                    }
                }
            }
        }
        return removed;
    }

    private static boolean canPlayerHarvest(EntityPlayerMP player, Block b, int meta) {
        // Meta-aware variant: modded ores set per-meta harvest levels
        // (GT5U material dependent levels).
        return b.canHarvestBlock(player, meta);
    }

    private static void sendConfirm(EntityPlayerMP player, List<int[]> done) {
        List<long[]> data = new ArrayList<>(done.size());
        for (int[] p : done) {
            data.add(new long[] { p[0], p[1], p[2] });
        }
        OmniExcavate.NETWORK.sendTo(new SelectionSyncPacket(data, true, currentMode(player.getUniqueID())), player);
    }

    private static int currentMode(UUID id) {
        return MODES.getOrDefault(id, 0);
    }

    /**
     * Computes the blocks to excavate for the origin at (ox, oy, oz). The mode
     * index dispatches into Config.MODE_NAMES: 0 = Vein (BFS flood), 1 = Tunnel
     * (1x1 along the facing), 2 = Wide Tunnel (3x3 cross-section along the
     * facing), 3 = Cube 3x3, 4 = Stairs Down, 5 = Stairs Up. Every candidate
     * goes through the same seen/range/blacklist guards; block-type matching
     * applies only to Vein and Cube 3x3 (FTBU-style: tunnels and stairs dig
     * through whatever is in the way). The origin participates in every shape
     * (outline + count include it; during a real break it is already air).
     */
    private static List<int[]> computeSelection(WorldServer world, int ox, int oy, int oz, Block origin, int originMeta,
        int mode, int limit, EntityPlayerMP player) {
        List<int[]> result = new ArrayList<>();
        if (limit <= 0) {
            return result;
        }
        switch (mode) {
            case 1:
                return computeTunnel(world, ox, oy, oz, origin, originMeta, limit, lookStep(player), false);
            case 2:
                return computeTunnel(world, ox, oy, oz, origin, originMeta, limit, lookStep(player), true);
            case 3:
                return computeCube(world, ox, oy, oz, origin, originMeta, limit);
            case 4:
                return computeStairs(world, ox, oy, oz, origin, originMeta, limit, horizontalStep(player), true);
            case 5:
                return computeStairs(world, ox, oy, oz, origin, originMeta, limit, horizontalStep(player), false);
            default:
                return computeVein(world, ox, oy, oz, origin, originMeta, limit);
        }
    }

    /** Mode 0: BFS flood fill through every connected matching neighbor. */
    private static List<int[]> computeVein(WorldServer world, int ox, int oy, int oz, Block origin, int originMeta,
        int limit) {
        List<int[]> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Deque<int[]> queue = new ArrayDeque<>();
        enqueue(queue, seen, ox, oy, oz, world, origin, originMeta, ox, oy, oz);
        // Origin itself is already broken/aimed and must not appear twice, but it
        // still seeds the BFS expansion - skipping it before expanding the
        // neighbors would end the flood fill immediately with an empty selection.
        while (!queue.isEmpty() && result.size() < limit) {
            int[] cur = queue.poll();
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
            result.add(cur);
        }
        return result;
    }

    /**
     * Modes 1/2: 1x1 or 3x3 cross-section swept along the look step, which
     * follows pitch - looking down tunnels straight down. The cross-section
     * spans the two axes perpendicular to the step axis.
     */
    private static List<int[]> computeTunnel(WorldServer world, int ox, int oy, int oz, Block origin, int originMeta,
        int limit, int[] step, boolean wide) {
        List<int[]> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int depth = Math.min(Config.tunnelDepth(), limit);
        for (int i = 0; i < depth && result.size() < limit; i++) {
            int cx = ox + step[0] * i;
            int cy = oy + step[1] * i;
            int cz = oz + step[2] * i;
            if (!wide) {
                addShapeCell(world, result, seen, cx, cy, cz, origin, originMeta, ox, oy, oz, limit, false);
                continue;
            }
            if (step[0] != 0) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        addShapeCell(
                            world,
                            result,
                            seen,
                            cx,
                            cy + dy,
                            cz + dz,
                            origin,
                            originMeta,
                            ox,
                            oy,
                            oz,
                            limit,
                            false);
                    }
                }
            } else if (step[1] != 0) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        addShapeCell(
                            world,
                            result,
                            seen,
                            cx + dx,
                            cy,
                            cz + dz,
                            origin,
                            originMeta,
                            ox,
                            oy,
                            oz,
                            limit,
                            false);
                    }
                }
            } else {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        addShapeCell(
                            world,
                            result,
                            seen,
                            cx + dx,
                            cy + dy,
                            cz,
                            origin,
                            originMeta,
                            ox,
                            oy,
                            oz,
                            limit,
                            false);
                    }
                }
            }
        }
        return result;
    }

    /** Mode 3: solid 3x3x3 cube around the origin. */
    private static List<int[]> computeCube(WorldServer world, int ox, int oy, int oz, Block origin, int originMeta,
        int limit) {
        List<int[]> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int dx = -1; dx <= 1 && result.size() < limit; dx++) {
            for (int dy = -1; dy <= 1 && result.size() < limit; dy++) {
                for (int dz = -1; dz <= 1 && result.size() < limit; dz++) {
                    addShapeCell(
                        world,
                        result,
                        seen,
                        ox + dx,
                        oy + dy,
                        oz + dz,
                        origin,
                        originMeta,
                        ox,
                        oy,
                        oz,
                        limit,
                        true);
                }
            }
        }
        return result;
    }

    /**
     * Modes 4/5: single-layer staircase descending (down) or ascending (up)
     * along the dominant horizontal direction, FTBU-style - one block per
     * step, so repeated excavations extend the stairs naturally.
     */
    private static List<int[]> computeStairs(WorldServer world, int ox, int oy, int oz, Block origin, int originMeta,
        int limit, int[] fwd, boolean down) {
        List<int[]> result = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int depth = Math.min(Config.tunnelDepth(), limit);
        for (int i = 0; i < depth && result.size() < limit; i++) {
            int x = ox + fwd[0] * i;
            int z = oz + fwd[2] * i;
            int y = oy + (down ? -i : i);
            addShapeCell(world, result, seen, x, y, z, origin, originMeta, ox, oy, oz, limit, false);
        }
        return result;
    }

    /**
     * Shared guard + add for all shape-based modes (vein uses enqueue instead).
     * Air and blacklisted blocks never qualify; origin block-type matching
     * applies only where the mode calls for it (Cube 3x3), tunnels and stairs
     * dig through whatever is in the way, FTBU-style.
     */
    private static void addShapeCell(WorldServer world, List<int[]> result, Set<Long> seen, int x, int y, int z,
        Block origin, int originMeta, int ox, int oy, int oz, int limit, boolean typeMatched) {
        if (result.size() >= limit || !seen.add(pack(x, y, z))) {
            return;
        }
        Block b = world.getBlock(x, y, z);
        if (b.isAir(world, x, y, z) || isBlacklisted(b)) {
            return;
        }
        if (typeMatched && !veinMatch(b, world.getBlockMetadata(x, y, z), origin, originMeta)) {
            return;
        }
        double distSq = square(x - ox) + square(y - oy) + square(z - oz);
        if (distSq > Config.maxRangeSq()) {
            return;
        }
        result.add(new int[] { x, y, z });
    }

    /**
     * Unit step along the dominant axis of the look vector, including pitch -
     * looking down steps straight down. Explicit deltas from the look vector
     * on purpose: 1.7.10's EnumFacing carries inverted east/west offsets
     * (EAST has frontOffsetX = -1), so enum offsets must not be trusted here.
     */
    private static int[] lookStep(EntityPlayerMP player) {
        Vec3 look = player.getLook(1.0F);
        double ax = Math.abs(look.xCoord);
        double ay = Math.abs(look.yCoord);
        double az = Math.abs(look.zCoord);
        if (ax >= ay && ax >= az) {
            return new int[] { look.xCoord > 0 ? 1 : -1, 0, 0 };
        }
        if (ay >= ax && ay >= az) {
            return new int[] { 0, look.yCoord > 0 ? 1 : -1, 0 };
        }
        return new int[] { 0, 0, look.zCoord > 0 ? 1 : -1 };
    }

    /** Unit step along the dominant horizontal axis (stairs always advance sideways). */
    private static int[] horizontalStep(EntityPlayerMP player) {
        Vec3 look = player.getLook(1.0F);
        if (Math.abs(look.xCoord) >= Math.abs(look.zCoord)) {
            return new int[] { look.xCoord > 0 ? 1 : -1, 0, 0 };
        }
        return new int[] { 0, 0, look.zCoord > 0 ? 1 : -1 };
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
        if (isBlacklisted(b)) {
            return false;
        }
        return veinMatch(b, world.getBlockMetadata(x, y, z), origin, originMeta);
    }

    /**
     * Vein membership. GregTech-style veins deliberately MIX materials, so a
     * registered ore chains through ANY other registered ore (captured from
     * OreDictionary.registerOre via our mixin) regardless of type or block
     * class - the vein is bounded by non-ore blocks like stone, which is what
     * makes whole multi-material veins excavate as one unit without any
     * per-ore configuration. Blocks nobody registered (TFC ore blocks, plain
     * stone) fall back to the classic same-block rule with matchSubtypes
     * applying; residual mismatches are correctable via the block blacklist.
     */
    private static boolean veinMatch(Block b, int m, Block origin, int originMeta) {
        if (Config.chainAcrossOreTypes() && OreNames.isRegisteredOre(origin, originMeta)
            && OreNames.isRegisteredOre(b, m)) {
            return true;
        }
        if (b != origin) {
            return false;
        }
        if (!Config.matchSubtypes()) {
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
        JOB_HAD_TOOL.remove(id);
        // A mid-operation logout abandons any buffered drops - if another
        // player is excavating at the same instant this also clears theirs;
        // vanishing drops beat misattributed ones.
        COLLECTED_DROPS.clear();
    }
}
