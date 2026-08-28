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

import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.brokestar.omniexcavate.Config;
import com.brokestar.omniexcavate.OmniExcavate;
import com.brokestar.omniexcavate.network.KeyStatePacket;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.eventhandler.EventBus;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public class ClientProxy extends com.brokestar.omniexcavate.CommonProxy {

    public static KeyBinding excavateKey;
    /** Modifier held while scrolling to cycle modes (FTB style); default Left Shift. */
    public static KeyBinding cycleModifier;
    private static boolean lastPressed = false;
    /** Guards against the event and polling wheel channels both cycling one notch. */
    private static long lastCycleMs = 0L;
    /**
     * Last tick any shift state was observed down. The GTNH environment here
     * loses the KeyBinding/hardware shift state during long holds (user report:
     * only a tap right after scrolling registers), so the modifier stays
     * active for a short sticky window after any sighting.
     */
    private static long modifierLastSeenMs = -(MODIFIER_STICKY_MS + 1L);
    private static final long MODIFIER_STICKY_MS = 2000L;

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        excavateKey = new KeyBinding("key.omniexcavate.excavate", Keyboard.KEY_R, "key.categories.omniexcavate");
        cycleModifier = new KeyBinding(
            "key.omniexcavate.cycleModifier",
            Keyboard.KEY_LSHIFT,
            "key.categories.omniexcavate");
        ClientRegistry.registerKeyBinding(excavateKey);
        ClientRegistry.registerKeyBinding(cycleModifier);

        // ALL TickEvent subclasses (ClientTick, RenderTick) fire on the FML bus;
        // RenderWorldLast fires on the Forge bus. Register each where its events live.
        EventBus fmlBus = FMLCommonHandler.instance()
            .bus();
        fmlBus.register(new ClientEvents());
        fmlBus.register(new InfoPanel());
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new SelectionRenderer());
        OmniExcavate.LOG.info("OmniExcavate client hooks registered (R = excavate, Shift+Wheel = mode)");
    }

    /** True while the excavate key is held; used by the HUD fade logic. */
    public static boolean isExcavateKeyDown() {
        return excavateKey != null && excavateKey.getIsKeyPressed();
    }

    /**
     * True while the mode-cycle modifier should be treated as held. Sources of
     * truth, refreshed every tick: the raw keyboard state for either physical
     * shift (left/right are distinct keycodes), and the KeyBinding pressed
     * field (hodgepodge remaps conflicting-key handling in GTNH packs). A
     * sighting keeps the modifier active for MODIFIER_STICKY_MS: tap-to-scroll
     * latency in the wild measures 0.5-0.8s and the raw shift state flaps in
     * ~1s bursts while held (likely input-method interference), so the window
     * must comfortably exceed both.
     */
    public static void refreshModifierSighting() {
        if (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)
            || (cycleModifier != null && cycleModifier.getIsKeyPressed())) {
            modifierLastSeenMs = System.currentTimeMillis();
        }
    }

    public static boolean isModifierKeyDown() {
        return System.currentTimeMillis() - modifierLastSeenMs <= MODIFIER_STICKY_MS;
    }

    /** DIAG (temporary): shift sighting state + hardware state of every modifier key. */
    private static String modifierDiag() {
        long stickyAgeMs = System.currentTimeMillis() - modifierLastSeenMs;
        return "stickyAge=" + stickyAgeMs
            + "ms | keybind="
            + (cycleModifier == null ? "null" : cycleModifier.getIsKeyPressed())
            + " LSHIFT="
            + Keyboard.isKeyDown(Keyboard.KEY_LSHIFT)
            + " RSHIFT="
            + Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)
            + " LCTRL="
            + Keyboard.isKeyDown(Keyboard.KEY_LCONTROL)
            + " RCTRL="
            + Keyboard.isKeyDown(Keyboard.KEY_RCONTROL);
    }

    /** Sends current key state if it changed; called each client tick. */
    public static void tickKeyState() {
        boolean pressed = excavateKey.getIsKeyPressed();
        if (pressed != lastPressed) {
            lastPressed = pressed;
            OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(pressed, false));
        }
        refreshModifierSighting();
        pollWheelForMode();
        diagLShiftTransitions();
    }

    /** DIAG (temporary): proves whether the game ever sees the LShift press. */
    private static void diagLShiftTransitions() {
        boolean down = Keyboard.isKeyDown(Keyboard.KEY_LSHIFT);
        if (down != lastDiagLShift) {
            lastDiagLShift = down;
            OmniExcavate.LOG.info("DIAG LSHIFT hw state -> {}", down);
        }
    }

    private static boolean lastDiagLShift = false;

    /**
     * Polling wheel channel: LWJGL's accumulated wheel delta (fed by
     * Display.update -> Mouse.poll each frame, read-and-clear semantics). In
     * some GTNH environments wheel deltas never surface as Forge MouseEvents,
     * while button events still do - so this channel is the reliable fallback.
     * Reading every tick (even with no modifier) keeps the accumulator from
     * triggering a spurious cycle when the modifier is first pressed.
     */
    private static void pollWheelForMode() {
        int wheel = Mouse.getDWheel();
        if (wheel == 0 || !isModifierKeyDown()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastCycleMs < 150L) {
            return; // the MouseEvent channel already cycled for this notch
        }
        lastCycleMs = now;
        cycleMode(wheel > 0, "poll");
    }

    /**
     * FTB style: while holding the modifier, the wheel cycles modes. Fired from
     * Forge's MouseEvent (per raw mouse event, Forge bus). Canceling the event
     * also stops the vanilla hotbar scroll, so behavior matches FTB-Ultimine.
     */
    @SubscribeEvent
    public void onMouseScroll(net.minecraftforge.client.event.MouseEvent event) {
        // DIAG (temporary): log every non-movement event (clicks + wheel) to
        // verify which events actually reach this handler in the wild.
        if (event.button != -1 || event.dwheel != 0) {
            OmniExcavate.LOG
                .info("DIAG mouse event: button={} state={} dwheel={}", event.button, event.buttonstate, event.dwheel);
        }
        // Wheel events report button=-1 with buttonstate=false (no button press).
        if (event.button != -1 || event.dwheel == 0) {
            return;
        }
        if (!isModifierKeyDown()) {
            // DIAG (temporary): shows why the modifier read as not-held.
            OmniExcavate.LOG.info("DIAG wheel rejected: {}", modifierDiag());
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastCycleMs < 150L) {
            event.setCanceled(true);
            return; // the polling channel already cycled for this notch
        }
        lastCycleMs = now;
        cycleMode(event.dwheel > 0, "event");
        event.setCanceled(true);
    }

    /** One mode cycle shared by both wheel channels: notify server + bump HUD. */
    private static void cycleMode(boolean next, String channel) {
        OmniExcavate.NETWORK.sendToServer(new KeyStatePacket(lastPressed, true));
        int modeCount = Config.modeCount();
        InfoPanel.setDisplayMode((InfoPanel.displayMode + (next ? 1 : -1) + modeCount) % modeCount);
        // Pop the HUD up briefly so the change is visible even without R held.
        InfoPanel.flashMode();
        // DIAG (temporary): proves the wheel cycle executed end to end.
        OmniExcavate.LOG.info("DIAG wheel cycle ({}): dwheel>0={} -> mode {}", channel, next, InfoPanel.displayMode);
    }
}
