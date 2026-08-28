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
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.StatCollector;

import com.brokestar.omniexcavate.Config;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * FTB-Ultimine style info panel, top-left: status line (colored), mode name,
 * selected block count and a cooldown progress bar. Layout and palette follow
 * FTBU: dark translucent panel, white body text, one colored accent line per
 * state, everything fading with the excavate key.
 */
@SideOnly(Side.CLIENT)
public class InfoPanel extends Gui {

    private float alpha;
    /** Mode index mirrored from server sync for display. */
    public static volatile int displayMode;
    public static volatile boolean cooldownActive;
    /** While set, the HUD stays visible even if neither key is held (mode-change pop-up). */
    private static volatile long flashUntilMs;

    public static void setDisplayMode(int mode) {
        displayMode = mode;
    }

    /** Pops the HUD up for a moment so a mode change is visible without holding any key. */
    public static void flashMode() {
        flashUntilMs = System.currentTimeMillis() + 1500L;
    }

    /** Colors matching FTBU's palette. */
    private static final int COL_ACTIVE = 0xA3BE8C;
    private static final int COL_COOLDOWN = 0xBFBF6C;
    private static final int COL_INACTIVE = 0xBF616A;
    private static final int COL_BODY = 0xECEFF4;
    private static final int COL_MODE = 0xEBCB8B;

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        boolean held = ClientProxy.isExcavateKeyDown() || System.currentTimeMillis() < flashUntilMs;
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
        new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);

        List<Line> lines = new ArrayList<>();
        int blocks = ClientSelectionCache.getPreview()
            .size();
        if (cooldownActive) {
            lines.add(new Line(tr("omniexcavate.hud.cooldown"), COL_COOLDOWN));
        } else if (blocks > 0) {
            lines.add(new Line(tr("omniexcavate.hud.active"), COL_ACTIVE));
        } else {
            lines.add(new Line(tr("omniexcavate.hud.noTarget"), COL_INACTIVE));
        }
        lines.add(new Line(String.format(tr("omniexcavate.hud.mode"), modeName()), COL_MODE));
        if (blocks > 0) {
            lines.add(new Line(String.format(tr("omniexcavate.hud.blocks"), blocks), COL_BODY));
        }

        int lineHeight = font.FONT_HEIGHT + 1;
        int textWidth = 0;
        for (Line l : lines) {
            textWidth = Math.max(textWidth, font.getStringWidth(l.text));
        }
        int inset = 3;
        int boxW = textWidth + inset * 2;
        int boxH = lines.size() * lineHeight + inset * 2 - 1;
        float a = alpha;

        drawPanel(0, 0, boxW, boxH, a);

        int y = inset;
        for (Line l : lines) {
            font.drawStringWithShadow(l.text, inset, y, argb(l.color, a));
            y += lineHeight;
        }
    }

    /** Localized HUD string; falls back to the key itself if untranslated. */
    private static String tr(String key) {
        return StatCollector.translateToLocal(key);
    }

    /** Localized mode name; falls back to the config's English name. */
    private static String modeName() {
        String key = "omniexcavate.mode." + displayMode;
        if (StatCollector.canTranslate(key)) {
            return StatCollector.translateToLocal(key);
        }
        return Config.modeName(displayMode);
    }

    /** FTBU-style panel: translucent dark fill with a 1px lighter border. */
    private void drawPanel(int x0, int y0, int x1, int y1, float a) {
        int fill = ((int) (0.5f * a * 255) << 24) | 0x1A1C20;
        int border = ((int) (0.6f * a * 255) << 24) | 0x8D9198;
        Gui.drawRect(x0, y0, x1, y1, fill);
        Gui.drawRect(x0, y0, x1, y0 + 1, border);
        Gui.drawRect(x0, y1 - 1, x1, y1, border);
        Gui.drawRect(x0, y0, x0 + 1, y1, border);
        Gui.drawRect(x1 - 1, y0, x1, y1, border);
    }

    /** Packs ARGB with alpha applied to a solid RGB color. */
    private static int argb(int rgb, float a) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        int ai = (int) (a * 255.0f);
        return (ai << 24) | (r << 16) | (g << 8) | b;
    }

    private static class Line {

        final String text;
        final int color;

        Line(String text, int color) {
            this.text = text;
            this.color = color;
        }
    }
}
