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

import java.util.ArrayList;
import java.util.List;

import com.brokestar.omniexcavate.client.ClientSelectionCache;
import com.brokestar.omniexcavate.client.InfoPanel;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * S2C: pushes the server-computed selection (or confirmation/final state of
 * broken positions) to the owning client for outline rendering only. The
 * client never predicts block destruction with this data.
 */
public class SelectionSyncPacket implements IMessage {

    private List<long[]> positions = new ArrayList<>();
    /** true: blocks were just broken server-side, client should refresh those spots; false: preview update */
    private boolean confirm;
    /** Server-authoritative mode index; the client HUD adopts this so both sides can't drift apart. */
    private int mode;

    public SelectionSyncPacket() {}

    public SelectionSyncPacket(List<long[]> positions, boolean confirm, int mode) {
        this.positions = positions;
        this.confirm = confirm;
        this.mode = mode;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        confirm = buf.readBoolean();
        mode = buf.readByte();
        int n = buf.readByte() & 0xFF;
        positions = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            positions.add(new long[] { buf.readLong(), buf.readLong(), buf.readLong() });
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeBoolean(confirm);
        buf.writeByte(mode);
        int n = Math.min(positions.size(), 255);
        buf.writeByte(n);
        for (int i = 0; i < n; i++) {
            long[] p = positions.get(i);
            buf.writeLong(p[0]);
            buf.writeLong(p[1]);
            buf.writeLong(p[2]);
        }
    }

    public static class Handler implements IMessageHandler<SelectionSyncPacket, IMessage> {

        @Override
        public IMessage onMessage(SelectionSyncPacket message, MessageContext ctx) {
            // Client side only (registered on Side.CLIENT): adopt the server's
            // authoritative mode so the HUD label always matches the server.
            InfoPanel.setDisplayMode(message.mode);
            if (message.confirm) {
                // Server finished breaking these; ask client renderer to clear cached outlines.
                ClientSelectionCache.clearPreview();
            } else {
                ClientSelectionCache.updatePreview(message.positions);
            }
            return null;
        }
    }
}
