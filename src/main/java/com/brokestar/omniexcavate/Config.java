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

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.common.config.Configuration;

public final class Config {

    private static Configuration config;

    private static int maxBlocks = 64;
    private static double maxRange = 16.0D;
    private static float exhaustionPerBlock = 0.005F;
    private static boolean ignoreTool = false;
    private static boolean stopWhenToolBreaks = true;
    /** Blocks harder than this hardness will not be excavated alongside softer origins. */
    private static float maxHardness = 50.0F;

    private static final String[] MODE_NAMES = { "Vein", "Tunnel" };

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
}
