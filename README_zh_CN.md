# OmniExcavate

[English](README.md) | 简体中文

**Minecraft 1.7.10**（Forge 10.13.4.1614）的服务端权威连锁挖矿 mod。
按住一个键即可挖掉整条矿脉——设计上从根源杜绝老式连锁 mod 的幽灵方块
（客户端/服务端不同步）问题。

<!-- omit in toc -->
## 功能特性

- **服务端权威挖掘**——客户端只上报按键状态，服务端计算选区、推送预览、
  通过标准游戏路径破坏方块。无客户端预测，"服务端挖了客户端还显示"的
  经典幽灵方块（TFC 世界会致命）没有任何产生路径。
- **确认自愈**——每批破坏结束后，向操作者发送覆盖所有已改方块位置的确认包，
  即使个别方块更新包丢失或乱序也能自动纠正。
- **实时预览**——按住挖掘键时，白色线框逐 tick 刷新，精确显示将被挖掉的方块。
- **六种模式**（按 **V** 循环切换）：
  | 模式 | 形状 |
  |---|---|
  | 矿脉 Vein | BFS 泛洪，连通的同类型方块 |
  | 隧道 Tunnel | 沿视线方向的 1×1 隧道（跟随俯仰角——向下看即向下挖） |
  | 宽隧道 Wide Tunnel | 沿视线方向的 3×3 截面隧道 |
  | 3x3 立方 Cube 3x3 | 目标方块周围的 3×3×3 立方（仅同类型） |
  | 下行楼梯 Stairs Down | 沿视线下行的单层楼梯 |
  | 上行楼梯 Stairs Up | 沿视线上行的单层楼梯 |
- **FTB-Ultimine 风格 HUD**——左上角面板显示状态/当前模式/方块数量，
  切换模式时自动弹出。
- **掉落聚合**——挖出的物品与经验球在操作期间被收集，结束时统一放在你
  脚上方一格（零速度）：不散落、不会卡进方块里。
- **守卫机制**——方块黑名单、单次上限、距离上限、硬度上限、工具/饥饿/
  工具耐久检查、分帧破坏（`blocksPerTick`）避免卡顿。

## 按键（可在控制设置中重绑）

| 按键 | 动作 |
|---|---|
| **R**（长按） | 连锁挖掘准星目标方块 |
| **V**（单击） | 循环切换挖掘模式 |

## 安装

1. 安装 [Forge](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.7.10.html) 10.13.4.1614 for Minecraft 1.7.10。
2. 从 [Releases](../../releases) 下载 mod jar，放进 `mods/` 文件夹。

## 配置（`config/omniexcavate.cfg`）

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `maxBlocks` | 64 | 单次操作最多挖掘的方块数（创造模式无上限） |
| `blocksPerTick` | 4 | 任务进行时每 tick 破坏的方块数 |
| `maxRange` | 16.0 | 距原点的最大距离 |
| `exhaustionPerBlock` | 0.005 | 每个方块的饥饿消耗 |
| `ignoreTool` | false | 忽略当前工具能否收获该方块 |
| `emptyHandCanChain` | true | 允许空手连锁挖矿 |
| `stopWhenToolBreaks` | true | 工具损坏后停止本次操作 |
| `maxHardness` | 50.0 | 硬度高于此值的方块跳过 |
| `matchSubtypes` | true | 匹配原方块的全部元数据变体 |
| `chainAcrossOreTypes` | true | 注册过的矿互相连锁——GT 式混合矿脉整体一次挖完 |
| `tunnelDepth` | 16 | 隧道/宽隧道/楼梯模式的挖掘深度 |
| `cooldownTicks` | 0 | 两次操作之间的冷却 |
| `xpPerBlock` | 0.0 | 每个方块消耗的经验值 |
| `collectDropsToPlayer` | true | 聚合掉落物并放在挖掘玩家脚下 |
| `blockBlacklist` | [] | 永不挖掘的方块注册名 |
| `toolBlacklist` | [] | 永不触发连锁的持有物品注册名 |

## 构建

```bash
./gradlew build
```

产物在 `build/libs/`。需要 JDK 21+（GTNH 工具链通过 Jabel 编译到 Java 8 字节码）。

## 设计说明（为什么没有幽灵方块）

老式 1.7.10 连锁挖矿 mod 通常在第一次破坏后向客户端发一圈"要不要连锁"
（一个完整往返）、依赖客户端破坏预测，有的还在错误路径上让
`captureBlockSnapshots` 保持开启——这会静默吞掉之后**所有**服务端到客户端
的方块更新，直到 F3+A。OmniExcavate 的做法：

1. 上行只发送一个布尔按键状态包；
2. 选区全部在服务端计算，推送给客户端的数据仅用于渲染；
3. 破坏只走标准 `setBlock`/掉落路径（每次改动由原版自行广播）；
4. 每批破坏后向操作者发送覆盖所有已改位置的确认包，作为自愈兜底。

## 许可证

GPL-3.0 —— 见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。
OmniExcavate 为原创实现：仅从 FTB-Ultimine（All Rights Reserved，© Feed The
Beast Ltd）与 OreExcavation 的公开可观察行为研究机制，未复制两者任何源码。
