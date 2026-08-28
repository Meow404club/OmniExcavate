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

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.opengl.GL11;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;

/**
 * Draws white wireframe outlines around every block of the server-pushed
 * selection. Purely cosmetic: destruction never happens client-side.
 */
public class SelectionRenderer {

    private static final double EXPAND = 0.002D;

    public static void register() {
        MinecraftForge.EVENT_BUS.register(new SelectionRenderer());
    }

    @SubscribeEvent
    public void onRenderWorldLast(RenderWorldLastEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.thePlayer;
        if (player == null) {
            return;
        }
        List<long[]> blocks = ClientSelectionCache.getPreview();
        if (blocks.isEmpty()) {
            return;
        }

        double px = player.lastTickPosX + (player.posX - player.lastTickPosX) * event.partialTicks;
        double py = player.lastTickPosY + (player.posY - player.lastTickPosY) * event.partialTicks;
        double pz = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * event.partialTicks;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_LINE_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glLineWidth(2.5F);

        Tessellator tess = Tessellator.instance;
        tess.startDrawing(GL11.GL_LINES);
        tess.setTranslation(-px, -py, -pz);

        for (long[] p : blocks) {
            drawBoxEdges(tess, p[0], p[1], p[2]);
        }

        tess.draw();

        tess.setTranslation(0, 0, 0);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        GL11.glPopAttrib();
    }

    private static void drawBoxEdges(Tessellator tess, long x, long y, long z) {
        double x0 = x - EXPAND, x1 = x + 1 + EXPAND;
        double y0 = y - EXPAND, y1 = y + 1 + EXPAND;
        double z0 = z - EXPAND, z1 = z + 1 + EXPAND;
        float r = 1f, g = 1f, b = 1f, a = 0.85f;

        // bottom rectangle
        line(tess, x0, y0, z0, x1, y0, z0, r, g, b, a);
        line(tess, x1, y0, z0, x1, y0, z1, r, g, b, a);
        line(tess, x1, y0, z1, x0, y0, z1, r, g, b, a);
        line(tess, x0, y0, z1, x0, y0, z0, r, g, b, a);
        // top rectangle
        line(tess, x0, y1, z0, x1, y1, z0, r, g, b, a);
        line(tess, x1, y1, z0, x1, y1, z1, r, g, b, a);
        line(tess, x1, y1, z1, x0, y1, z1, r, g, b, a);
        line(tess, x0, y1, z1, x0, y1, z0, r, g, b, a);
        // verticals
        line(tess, x0, y0, z0, x0, y1, z0, r, g, b, a);
        line(tess, x1, y0, z0, x1, y1, z0, r, g, b, a);
        line(tess, x1, y0, z1, x1, y1, z1, r, g, b, a);
        line(tess, x0, y0, z1, x0, y1, z1, r, g, b, a);
    }

    private static void line(Tessellator tess, double ax, double ay, double az, double bx, double by, double bz,
        float r, float g, float b, float a) {
        tess.setColorRGBA_F(r, g, b, a);
        tess.addVertex(ax, ay, az);
        tess.setColorRGBA_F(r, g, b, a);
        tess.addVertex(bx, by, bz);
    }
}
