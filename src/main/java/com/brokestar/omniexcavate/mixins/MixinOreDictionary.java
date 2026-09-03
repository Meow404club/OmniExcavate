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
package com.brokestar.omniexcavate.mixins;

import net.minecraft.item.ItemStack;
import net.minecraftforge.oredict.OreDictionary;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.brokestar.omniexcavate.server.OreNames;

/**
 * Captures every OreDictionary registration at the source. OreDictionary is
 * the funnel every 1.7.10 mod registers its ores through, so hooking it here
 * gives us canonical ore identities for chain matching without referencing
 * any mod class - mods that are absent simply never register anything and
 * their blocks fall back to strict block+meta matching.
 */
@Mixin(value = OreDictionary.class, remap = false)
public abstract class MixinOreDictionary {

    /**
     * The (String, ItemStack) overload is the public entry every mod uses;
     * the deprecated int-id path is not hooked (nobody registers by id).
     * Forge classes are not obfuscated, so the target is literal.
     */
    @Inject(
        method = "registerOre(Ljava/lang/String;Lnet/minecraft/item/ItemStack;)V",
        at = @At("HEAD"),
        remap = false,
        require = 1)
    private static void omniexcavate$captureOreRegistration(String name, ItemStack ore, CallbackInfo ci) {
        OreNames.capture(name, ore);
    }
}
