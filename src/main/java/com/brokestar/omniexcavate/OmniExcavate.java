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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.brokestar.omniexcavate.network.KeyStatePacket;
import com.brokestar.omniexcavate.network.SelectionSyncPacket;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;

@Mod(modid = OmniExcavate.MODID, version = Tags.VERSION, name = "OmniExcavate", acceptedMinecraftVersions = "[1.7.10]")
public class OmniExcavate {

    public static final String MODID = "omniexcavate";
    public static final Logger LOG = LogManager.getLogger(MODID);

    public static SimpleNetworkWrapper NETWORK;

    @SidedProxy(
        clientSide = "com.brokestar.omniexcavate.client.ClientProxy",
        serverSide = "com.brokestar.omniexcavate.CommonProxy")
    public static CommonProxy proxy;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Config.load(event.getSuggestedConfigurationFile());
        NETWORK = NetworkRegistry.INSTANCE.newSimpleChannel(MODID);
        // C2S: key state; S2C: selection preview for rendering
        NETWORK.registerMessage(KeyStatePacket.Handler.class, KeyStatePacket.class, 0, Side.SERVER);
        NETWORK.registerMessage(SelectionSyncPacket.Handler.class, SelectionSyncPacket.class, 1, Side.CLIENT);
        proxy.preInit(event);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }
}
