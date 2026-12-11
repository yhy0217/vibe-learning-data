---
id: nmxibs51c56s4
title: Structural Hazard 与硬件前提
summary: 拆解无 Structural Hazard 所需的 4 项隐含硬件前提，以及端口或资源冲突时的 Stall 仲裁规则。
tags: [ECE 320, Pipeline, Structural Hazard, 微架构]
sourceTopic: mxgtzruhcj4
sourceTitle: "Unit 5: pipeline"
sourceQa: mxibcyfg9l7e
sourceThread: mxia004qvhou
createdAt: "2026-12-11T01:46:47.040Z"
updatedAt: "2026-12-11T01:46:47.040Z"
---

## 核心定位
**Structural Hazard（结构冒险）**指同一时钟周期内，流水线中多条指令争抢同一份独占硬件资源。标准 5 级 / 7 级流水线能无冲突并行，背后依赖一整套隐含的 **No Structural Hazards** 硬件前提；一旦拆掉前提，就必须通过 **Stall（停顿）** 仲裁资源。

## 结构骨架
无结构冒险的流水线隐含 **4 项硬件前提**：
- **IMEM / DMEM 分离（或端口充足）**：`F` 级恒为 Read，`M` 级按指令为 Read（`lw`）或 Write（`sw`）$\rightarrow$ 需独立物理内存，或具备同时支持 **`2R` 与 `1R1W`** 的多端口能力。
- **RegFile（寄存器堆）$\ge$ `2R1W`**：同拍 `D` 级最多读 `rs1`、`rs2`，`W` 级写 `rd` $\rightarrow$ 3 个访问必须有独立端口，否则 `D`/`W` 抢口。
- **多拍功能单元内部 Pipelined（流水化）**：如 `X1-X2`、`M1-M2` 拆成多级，要求 ALU / DMEM 内部已切分，每拍都能吞进新指令；若为 **Unpipelined（非流水化）**，连续同类指令会在入口撞车。
- **Dedicated Adder（专用加法器）算 `PC + 4`**：`F` 级不能借用 `X` 级 ALU，否则取指每拍都会与算术/访存指令冲突。

**冲突仲裁与做题接入（叠一层 Resource Reservation Table / 资源占用表）**：
- **老指令优先（Older-first）**：同拍抢同一硬件时，永远让更老的指令先用，年轻指令在进入该硬件前的那一拍被迫 **Stall**，避免流水线死锁。
- **做题入口**：在「第 0 步（锁硬件开关）」多检查一项——是否存在**共享端口**或**非流水化多周期单元**。

## 关键权衡（Tradeoffs）
| 硬件配置 | 冲突表现 | 面积/成本 vs 性能权衡 |
| :--- | :--- | :--- |
| **独立 IMEM + DMEM** | `F` 与 `M` 零冲突 | 面积与布线成本高，但吞吐最稳（标准流水线默认） |
| **统一内存 `1R1W`** | `F + sw` 可并行，但 `F + lw` 触发 1 拍 Stall | 省端口面积，但读密集代码会频繁插气泡 |
| **统一内存 `1RW`（单口）** | 凡 `M` 级有 `lw`/`sw`，同拍 `F` 级必 Stall 1 拍 | 硬件最省，但结构冒险最频繁 |
| **Unpipelined 多周期单元** | 连续同类指令（即使无 RAW）在入口等单元释放 | 省去内部流水寄存器，牺牲连续指令吞吐 |

## 避坑与边界
1. **统一内存只给 `1R1W` 并不够！**：最易忽略的卡点——`F` 级取指是 Read，`M` 级遇到 `lw` 也是 Read，同拍需求是 **`2R`（两读）**而非 `1R1W`。因此 `1R1W` 只能应付 `F + sw`，碰到 `F + lw` 照样爆发 Structural Hazard。
2. **没有数据依赖（无 RAW）也会卡住**：在 Unpipelined 2-cycle 乘法器（或非流水化 `M1-M2`）中，两条紧挨的 `mul`（或 `lw`）哪怕寄存器完全无关，第二条也必须在进入前多等 1 拍。
3. **样例没撞车 $\neq$ 硬件无隐患**：例如 7 级流水线里非流水化 `M1-M2` 若两条访存刚好隔开（如 C5–C6 与 C8–C9）不会冲突，但只要两条 `lw`/`sw` 紧挨着就会在进 `M1` 前卡住 1 拍。

## 10 秒自测
1. 如果 IMEM 和 DMEM 共用一块 `1R1W` 物理内存，流水线什么时候仍会发生 Structural Hazard？该谁让路？
<details><summary>点击核对要点</summary>
当老指令在 <code>M</code> 级执行 <code>lw</code>（Read），同时年轻指令在 <code>F</code> 级取指（Read）时，同拍需要 <code>2R</code>，超出 <code>1R1W</code> 能力。按<strong>老指令优先</strong>规则，年轻指令把 <code>F</code> 级往后推 1 拍（Stall）。
</details>

2. 两条寄存器完全无关的 <code>mul</code> 紧挨着进入一个 Unpipelined 2-cycle 乘法器，第二条会在哪一拍、为什么停顿？
<details><summary>点击核对要点</summary>
虽无 RAW 数据冒险，但第一条 <code>mul</code> 占满 2 拍（如 C3–C4）才释放乘法器，第二条 <code>mul</code> 必须在 <code>D</code> 级多等 1 拍，直到 C5 乘法器空闲才能进入 <code>X1</code>。
</details>
