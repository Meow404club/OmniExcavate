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
package com.brokestar.omniexcavate.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.EnumChatFormatting;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * FTB-Ultimine style info panel in the top-left corner: status line, current
 * mode, block count of the server-pushed selection, and a cooldown progress
 * bar. Fades in/out with the excavate key like the original.
 */
@SideOnly(Side.CLIENT)
public class InfoPanel {

    private float alpha;
    /** Mode index mirrored from server sync for display. */
    public static volatile int displayMode;
    private static volatile boolean cooldownActive;

    public static void setDisplayMode(int mode) {
        displayMode = mode;
    }

    public static void setCooldownActive(boolean active) {
        cooldownActive = active;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        boolean held = ClientProxy.isExcavateKeyDown();
        alpha = held ? Math.min(alpha + 0.1F, 1.0F) : Math.max(alpha - 0.1F, 0.0F);
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || alpha <= 0.02F) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) {
            return;
        }
        FontRenderer font = mc.fontRenderer;
        ScaledResolution res = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);

        List<String> lines = new ArrayList<>();
        boolean hasSelection = ClientSelectionCache.getPreview()
            .size() > 0;
        if (cooldownActive) {
            lines.add(EnumChatFormatting.YELLOW + "Excavate: cooling down");
        } else if (hasSelection) {
            lines.add(EnumChatFormatting.GREEN + "Excavate: active");
        } else {
            lines.add(EnumChatFormatting.RED + "Excavate: no target");
        }
        lines.add(EnumChatFormatting.WHITE + "Mode: " + EnumChatFormatting.YELLOW + modeName());
        if (hasSelection) {
            lines.add(
                EnumChatFormatting.WHITE + "Blocks: "
                    + EnumChatFormatting.AQUA
                    + ClientSelectionCache.getPreview()
                        .size());
        }

        int pad = 3;
        int lineHeight = font.FONT_HEIGHT + 1;
        int width = 0;
        for (String l : lines) {
            width = Math.max(width, font.getStringWidth(l));
        }
        int boxW = width + pad * 2;
        int boxH = lines.size() * lineHeight + pad * 2;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

        // Panel background + border, FTB style dark gray.
        float a = 0.55F * alpha;
        GL11.glColor4f(0.12F, 0.13F, 0.15F, a);
        drawRect(-1, -1, boxW + 1, boxH + 1);
        GL11.glColor4f(0.45F, 0.47F, 0.50F, a);
        drawRect(-1, -1, boxW + 1, pad);
        drawRect(-1, boxH - pad, boxW + 1, boxH + 1);
        drawRect(-1, -1, pad, boxH + 1);
        drawRect(boxW + 1 - pad, -1, boxW + 1, boxH + 1);

        GL11.glEnable(GL11.GL_TEXTURE_2D);
        int y = pad;
        for (String l : lines) {
            font.drawStringWithShadow(l, pad, y, ((int) (0xECEFF4 * alpha) << 8) | (int) (255 * alpha));
            y += lineHeight;
        }

        GL11.glColor4f(1f, 1f, 1f, 1f);
        GL11.glPopAttrib();
    }

    private static String modeName() {
        String[] modes = { "Vein", "Tunnel" };
        return modes[displayMode % modes.length];
    }

    private static void drawRect(float x0, float y0, float x1, float y1) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x0, y1);
        GL11.glVertex2f(x1, y1);
        GL11.glVertex2f(x1, y0);
        GL11.glVertex2f(x0, y0);
        GL11.glEnd();
    }
}
