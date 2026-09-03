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

import java.util.HashMap;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

/**
 * Registry of ore dictionary names per (block, meta), captured live from
 * {@code OreDictionary.registerOre} through our mixin. The ore dictionary is
 * the one registration point every 1.7.10 mod funnels its ores through
 * (GT5U, GT6, TFC, IC2, ...), so this works without per-ore configuration and
 * without referencing any mod class. Chaining compares these canonical names:
 * the same registered ore can never flood into a different one.
 *
 * Fallback for blocks nobody registered: exact block + metadata (tight), and
 * mistakes are correctable through the block blacklist config.
 */
public final class OreNames {

    /** (blockId << 16 | meta) -> registered ore dictionary name. */
    private static final Map<Long, String> BY_META = new HashMap<>();
    /** Block -> name registered with a wildcard damage value. */
    private static final Map<Block, String> BY_BLOCK = new HashMap<>();

    private OreNames() {}

    /**
     * Called from MixinOreDictionary on every OreDictionary registration.
     * Only "ore*" names are tracked - they identify minable ores by
     * convention; dusts/ingots/gems and non-ore names are irrelevant to
     * vein grouping.
     */
    public static void capture(String name, ItemStack stack) {
        if (name == null || stack == null || !name.startsWith("ore")) {
            return;
        }
        Item item = stack.getItem();
        if (!(item instanceof ItemBlock)) {
            return; // drop-item registrations (oreChunk etc.) carry no block identity
        }
        Block block = ((ItemBlock) item).field_150939_a;
        if (block == null) {
            return;
        }
        int meta = stack.getItemDamage();
        if (meta == OreDictionary.WILDCARD_VALUE) {
            BY_BLOCK.put(block, name);
        } else {
            BY_META.put(key(block, meta), name);
        }
    }

    /** True when this block state was registered under an "ore*" name. */
    public static boolean isRegisteredOre(Block block, int meta) {
        return nameOf(block, meta) != null;
    }

    /**
     * The registered ore dictionary name for this block state, or null when
     * nobody registered it (wildcard entries back meta-specific lookups).
     */
    public static String nameOf(Block block, int meta) {
        String name = BY_META.get(key(block, meta));
        if (name != null) {
            return name;
        }
        return BY_BLOCK.get(block);
    }

    private static long key(Block block, int meta) {
        return ((long) Block.getIdFromBlock(block) << 16) | (meta & 0xFFFFL);
    }
}
