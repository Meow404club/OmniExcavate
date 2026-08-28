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
package com.brokestar.omniexcavate.network;

import com.brokestar.omniexcavate.OmniExcavate;
import com.brokestar.omniexcavate.server.ExcavationTracker;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * C2S: reports the current state of the excavate key. The client never decides
 * anything about which blocks to mine - it only says "key is down/up" and the
 * server stays fully authoritative over selection and breaking.
 */
public class KeyStatePacket implements IMessage {

    private boolean pressed;
    private boolean cycleMode;

    public KeyStatePacket() {}

    public KeyStatePacket(boolean pressed, boolean cycleMode) {
        this.pressed = pressed;
        this.cycleMode = cycleMode;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pressed = buf.readBoolean();
        cycleMode = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(pressed);
        buf.writeBoolean(cycleMode);
    }

    public static class Handler implements IMessageHandler<KeyStatePacket, IMessage> {

        @Override
        public IMessage onMessage(KeyStatePacket message, MessageContext ctx) {
            if (message.cycleMode) {
                // The new mode reaches the client HUD through SelectionSyncPacket
                // (server-authoritative) - this server handler must never touch
                // client-only classes.
                int newMode = ExcavationTracker.cycleMode(ctx.getServerHandler().playerEntity);
                // DIAG (temporary): proves the cycle packet reached the server.
                OmniExcavate.LOG.info("DIAG cycleMode packet -> mode {}", newMode);
            } else {
                ExcavationTracker.setKeyState(ctx.getServerHandler().playerEntity, message.pressed);
            }
            return null;
        }
    }
}
