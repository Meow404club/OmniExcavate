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

/**
 * Client-side cache of the server-pushed selection, used purely for outline
 * rendering. Never used for predicting block destruction - that is exactly
 * the design decision that keeps ghost blocks from ever appearing.
 */
public final class ClientSelectionCache {

    private static volatile List<long[]> preview = new ArrayList<>();

    private ClientSelectionCache() {}

    public static void updatePreview(List<long[]> positions) {
        preview = positions;
    }

    public static void clearPreview() {
        preview = new ArrayList<>();
    }

    public static List<long[]> getPreview() {
        return preview;
    }
}
