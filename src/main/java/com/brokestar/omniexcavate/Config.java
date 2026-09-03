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

import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.config.Configuration;

public final class Config {

    private static Configuration config;

    private static int maxBlocks = 64;
    private static int blocksPerTick = 4;
    private static double maxRange = 16.0D;
    private static float exhaustionPerBlock = 0.005F;
    private static boolean ignoreTool = false;
    private static boolean stopWhenToolBreaks = true;
    /** Blocks harder than this hardness will not be excavated alongside softer origins. */
    private static float maxHardness = 50.0F;
    private static boolean matchSubtypes = true;
    private static boolean chainAcrossOreTypes = true;
    private static int tunnelDepth = 16;
    private static long cooldownMs = 0L;
    private static double xpPerBlock = 0.0D;
    private static String[] blockBlacklist = new String[0];
    private static String[] toolBlacklist = new String[0];
    private static boolean collectDrops = true;
    private static boolean emptyHandCanChain = true;

    private static Set<String> blockBlacklistSet = new HashSet<>();
    private static Set<String> toolBlacklistSet = new HashSet<>();

    /**
     * Mode registry, single source of truth for count, HUD names and the
     * server-side selection dispatch (ExcavationTracker.computeSelection).
     */
    private static final String[] MODE_NAMES = { "Vein", "Tunnel", "Wide Tunnel", "Cube 3x3", "Stairs Down",
        "Stairs Up" };

    private Config() {}

    public static void load(File file) {
        config = new Configuration(file);
        syncFromConfig();
    }

    public static void syncFromConfig() {
        maxBlocks = config.getInt(
            "maxBlocks",
            "general",
            64,
            1,
            Integer.MAX_VALUE,
            "Maximum number of blocks excavated in one operation");
        blocksPerTick = config.getInt(
            "blocksPerTick",
            "general",
            4,
            1,
            Integer.MAX_VALUE,
            "Blocks broken per server tick while an excavation job is running (spread the load)");
        maxRange = config
            .get("general", "maxRange", 16.0D, "Maximum distance (blocks) from the origin a matching block may sit at")
            .getDouble(16.0D);
        exhaustionPerBlock = Float.parseFloat(
            config.get("general", "exhaustionPerBlock", 0.005D, "Hunger exhaustion added per excavated block")
                .getString());
        ignoreTool = config.getBoolean(
            "ignoreTool",
            "general",
            false,
            "If true, excavation ignores whether the held tool can actually harvest the block");
        stopWhenToolBreaks = config
            .getBoolean("stopWhenToolBreaks", "general", true, "Stop excavating once the held tool breaks");
        maxHardness = Float.parseFloat(
            config
                .get(
                    "general",
                    "maxHardness",
                    50.0F,
                    "Blocks with hardness above this are skipped during excavation (bedrock is always skipped)")
                .getString());
        matchSubtypes = config.getBoolean(
            "matchSubtypes",
            "general",
            true,
            "If true, all metadata variants of the origin block are matched (recommended for ores with states)");
        chainAcrossOreTypes = config.getBoolean(
            "chainAcrossOreTypes",
            "general",
            true,
            "Ore-dictionary-registered ores chain through ANY other registered ore regardless of type - GT-style veins deliberately mix materials, so a whole multi-material vein excavates as one unit (bounded by non-ore blocks). Set false to group strictly by block");
        tunnelDepth = config.getInt(
            "tunnelDepth",
            "general",
            16,
            1,
            Integer.MAX_VALUE,
            "How deep the Tunnel mode digs along the facing axis");
        cooldownMs = Long.parseLong(
            config.get("general", "cooldownTicks", 0, "Cooldown between excavations in ticks (0 = no cooldown)")
                .getString());
        xpPerBlock = config
            .get("general", "xpPerBlock", 0.0D, "Experience points charged per excavated block (0 = free)")
            .getDouble(0.0D);
        blockBlacklist = config.getStringList(
            "blockBlacklist",
            "general",
            new String[0],
            "Block registry names (modid:block) that are never excavated. Non-vanilla blocks default to their own modid");
        toolBlacklist = config.getStringList(
            "toolBlacklist",
            "general",
            new String[0],
            "Held item registry names (modid:item) that never trigger excavation");
        collectDrops = config.getBoolean(
            "collectDropsToPlayer",
            "general",
            true,
            "Aggregate dug-up item/XP drops and spawn them at the mining player's feet (one block up) when the operation finishes");
        emptyHandCanChain = config.getBoolean(
            "emptyHandCanChain",
            "general",
            true,
            "If true (default), chain mining works with an empty hand (skips the harvest check for the bare hand)");

        blockBlacklistSet = new HashSet<>(Arrays.asList(blockBlacklist));
        toolBlacklistSet = new HashSet<>(Arrays.asList(toolBlacklist));

        if (config.hasChanged()) {
            config.save();
        }
    }

    public static int maxBlocks(EntityPlayerMP player) {
        if (!player.capabilities.isCreativeMode) {
            return maxBlocks;
        }
        return Integer.MAX_VALUE;
    }

    public static int blocksPerTick(EntityPlayerMP player) {
        if (!player.capabilities.isCreativeMode) {
            return blocksPerTick;
        }
        return Integer.MAX_VALUE;
    }

    public static int modeCount() {
        return MODE_NAMES.length;
    }

    public static String modeName(int index) {
        return MODE_NAMES[index % MODE_NAMES.length];
    }

    public static double maxRangeSq() {
        return maxRange * maxRange;
    }

    public static float exhaustionPerBlock() {
        return exhaustionPerBlock;
    }

    public static boolean ignoreTool() {
        return ignoreTool;
    }

    public static boolean stopWhenToolBreaks() {
        return stopWhenToolBreaks;
    }

    public static float maxHardness() {
        return maxHardness;
    }

    public static boolean matchSubtypes() {
        return matchSubtypes;
    }

    public static boolean chainAcrossOreTypes() {
        return chainAcrossOreTypes;
    }

    public static boolean collectDropsToPlayer() {
        return collectDrops;
    }

    public static boolean emptyHandCanChain() {
        return emptyHandCanChain;
    }

    public static int tunnelDepth() {
        return tunnelDepth;
    }

    public static long cooldownMs() {
        return cooldownMs * 50L;
    }

    public static double xpPerBlock() {
        return xpPerBlock;
    }

    /**
     * XP check + deduction for one excavated block. No-op when xpPerBlock is 0.
     * Uses the 1.7.10 level curve (xpBarCap: 7+2L / 37+5(L-15) / 112+9(L-30)).
     */
    public static void takeXpCost(EntityPlayerMP player, int blocks) {
        if (xpPerBlock <= 0.0D || blocks <= 0) {
            return;
        }
        int total = (int) Math.round(xpPerBlock * blocks);
        if (total <= 0) {
            return;
        }
        if (player.experienceTotal < total) {
            return; // nothing to take
        }
        removeXp(player, total);
    }

    /** Removes raw XP points and refreshes level/progress + client sync. */
    private static void removeXp(EntityPlayerMP player, int amount) {
        player.experienceTotal -= amount;
        // Recompute level/progress from experienceTotal directly (authoritative,
        // matches the 1.7.10 curve).
        int lv = 0;
        int remaining = player.experienceTotal;
        while (lv < 24791) {
            int cap = xpBarCap(lv);
            if (remaining < cap) {
                break;
            }
            remaining -= cap;
            lv++;
        }
        player.experienceLevel = lv;
        player.experience = (float) remaining / (float) xpBarCap(lv);
    }

    private static int xpBarCap(int level) {
        if (level >= 30) {
            return 112 + (level - 30) * 9;
        }
        if (level >= 15) {
            return 37 + (level - 15) * 5;
        }
        return 7 + level * 2;
    }

    private static int xpSumToLevel(int level) {
        int sum = 0;
        for (int i = 0; i < level; i++) {
            sum += xpBarCap(i);
        }
        return sum;
    }

    public static boolean isBlockBlacklisted(String blockName) {
        return blockBlacklistSet.contains(blockName);
    }

    public static boolean isToolBlacklisted(String itemName) {
        return toolBlacklistSet.contains(itemName);
    }
}
