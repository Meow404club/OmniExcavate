# OmniExcavate

English | [简体中文](README_zh_CN.md)

Server-authoritative vein mining for **Minecraft 1.7.10** (Forge 10.13.4.1614).
Hold one key to excavate an entire ore vein — with a design built from the
ground up to avoid the ghost blocks (client/server desync) that older
excavation mods suffer from.

<!-- omit in toc -->
## Features

- **Server-authoritative excavation** — the client only reports key state.
  The server computes the selection, pushes a preview, and breaks blocks
  through the standard game path. No client-side prediction, so the classic
  "server mined it but the client still shows the block" ghost blocks
  (dangerous in TFC worlds) have no path to occur.
- **Confirmation self-heal** — after every break batch, the operator receives
  a packet covering every changed position, so even a dropped or reordered
  block update gets corrected.
- **Live preview** — white wireframe outlines show exactly which blocks will
  be excavated, refreshed every tick while the key is held.
- **Six modes** (press **V** to cycle):
  | Mode | Shape |
  |---|---|
  | Vein | BFS flood fill through connected blocks of the same type |
  | Tunnel | 1×1 tunnel along your view direction (follows pitch — look down to dig down) |
  | Wide Tunnel | 3×3 cross-section tunnel along your view direction |
  | Cube 3x3 | 3×3×3 cube around the target block (same type only) |
  | Stairs Down | Single-layer staircase descending along your view |
  | Stairs Up | Single-layer staircase ascending along your view |
- **FTB-Ultimine-style HUD** — top-left panel with status, current mode and
  block count; pops up briefly when you cycle modes.
- **Drop aggregation** — dug-up items and XP orbs are collected during the
  operation and placed at your feet (one block up, zero motion) when it
  finishes: no item shower, no drops stuck inside blocks.
- **Guards** — blacklist blocks, per-operation block cap, distance cap,
  hardness cap, tool/hunger/tool-break checks, staged breaking
  (`blocksPerTick`) to avoid lag spikes.

## Controls (rebindable in Controls)

| Key | Action |
|---|---|
| **R** (hold) | Excavate the targeted blocks |
| **V** (press) | Cycle the excavation mode |

## Installation

1. Install [Forge](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.7.10.html) 10.13.4.1614 for Minecraft 1.7.10.
2. Drop the mod jar from [Releases](../../releases) into your `mods/` folder.

## Configuration (`config/omniexcavate.cfg`)

| Option | Default | Description |
|---|---|---|
| `maxBlocks` | 64 | Maximum blocks excavated per operation (unlimited in creative) |
| `blocksPerTick` | 4 | Blocks broken per server tick while a job runs |
| `maxRange` | 16.0 | Maximum distance from the origin a matching block may sit at |
| `exhaustionPerBlock` | 0.005 | Hunger exhaustion per excavated block |
| `ignoreTool` | false | Ignore whether the held tool can harvest the block |
| `emptyHandCanChain` | true | Allow chain mining with an empty hand |
| `stopWhenToolBreaks` | true | Stop the operation once the held tool breaks |
| `maxHardness` | 50.0 | Blocks harder than this are skipped |
| `matchSubtypes` | true | Match all metadata variants of the origin block |
| `chainAcrossOreTypes` | true | Ore-dictionary-registered ores chain through any other registered ore - whole GT-style mixed veins excavate as one unit |
| `tunnelDepth` | 16 | How deep Tunnel/Wide Tunnel/Stairs modes dig |
| `cooldownTicks` | 0 | Cooldown between operations |
| `xpPerBlock` | 0.0 | Experience points charged per excavated block |
| `collectDropsToPlayer` | true | Aggregate drops and place them at the mining player's feet |
| `blockBlacklist` | [] | Block registry names never excavated |
| `toolBlacklist` | [] | Held item registry names that never trigger excavation |

## Building

```bash
./gradlew build
```

The jar lands in `build/libs/`. Requires JDK 21+ (the GTNH toolchain uses
Jabel to target Java 8 bytecode).

## Design notes (why there are no ghost blocks)

Older 1.7.10 vein-mining mods typically ask the client "should I chain?"
after the first break (a full round trip), rely on client-side destruction
prediction, and some keep `captureBlockSnapshots` enabled on error paths —
which silently suppresses **all** subsequent server-to-client block updates
until F3+A. OmniExcavate instead:

1. only sends a boolean key state packet upstream;
2. computes selections server-side and pushes them as data for rendering only;
3. breaks blocks exclusively through standard `setBlock`/drop paths (each
   change is broadcast by vanilla itself);
4. sends the operator a per-batch confirmation of every changed position as a
   self-heal net.

## License

GPL-3.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE).
OmniExcavate is an original work: mechanics were studied from publicly
observable behavior of FTB-Ultimine (All Rights Reserved, © Feed The Beast
Ltd) and OreExcavation; no source code from either project was copied.
