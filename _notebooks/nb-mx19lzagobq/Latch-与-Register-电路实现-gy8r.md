---
id: nmx2jktqrgy8r
title: Latch 与 Register 电路实现
summary: 用传输门与反相器对比 D-Latch 与主从 Register 电路，直觉解释驱动冲突与建立/保持时间来源。
tags: [CMOS, D-Latch, Register, 时序电路]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx2j31vxmhn1
sourceThread: mx2ivdy9x6c8
createdAt: "2026-11-30T00:40:43.923Z"
updatedAt: "2026-11-30T00:40:43.923Z"
---

## 核心定位
在现代 CMOS 芯片中，**D-Latch（锁存器）** 与 **Register（边沿触发寄存器 / D Flip-Flop）** 均由 **Transmission Gate（传输门，NMOS 与 PMOS 并联的双向开关）** 和 **Inverter（反相器）** 构成，用于实现状态存储与时序同步。两者本质差别仅在于：**D-Latch 用 1 套「开关 + 记忆环」，Register 将 2 套反相串联为 Master-Slave（主从结构）**。

## 结构骨架
- **D-Latch（电平敏感 / 单级结构）**
  - 写入期：`TG1` 导通、`TG2` 断开 -> 输入 `D` 经 `TG1` 穿透反相器链，输出随 `D` 实时变化。
  - 锁存期：`TG1` 断开、`TG2` 闭合 -> 两级反相器构成正反馈记忆环，保持当前比特。
- **Register / Master-Slave D Flip-Flop（边沿触发 / 主从结构）**
  - 气闸隔离：主级输入开关 `TG1` 与从级输入开关 `TG3` 反相控制，永远一开一关，彻底隔绝输入 `D` 与输出 `Q`。
  - 边沿交接：时钟跳变前主级采样 `D`；时钟沿瞬间主级关门锁存、从级开门将值送至 `Q`。
- **时序约束的电路物理来源**
  - **Setup Time（建立时间）**：时钟上升沿前，`D` 提前穿过 `TG1` 及主级两级反相器并稳定所需的时间，确保 `TG1` 关断、`TG2` 闭合时锁住正确值。
  - **Hold Time（保持时间）**：时钟上升沿刚到时，`TG1` 晶体管彻底关断所需的极短物理时间；期间 `D` 不可变化，防止新值趁门未关严溜入主级。

## 关键权衡（Tradeoffs）
| 维度 | D-Latch（锁存器） | Register（Master-Slave DFF） |
| :--- | :--- | :--- |
| **核心结构** | 1 套「开关 + 记忆环」 | 2 套反相串联（Master-Slave） |
| **触发机制** | 电平敏感（高电平透明） | 边沿触发（仅时钟跳变交接） |
| **晶体管开销** | 约 **8T**（2 反相器 + 2 传输门） | 约 **16~20T**（含本地时钟反相与输出缓冲） |
| **抗输入抖动** | 弱（高电平时 `D` 变则 `Q` 变） | 强（`TG1`/`TG3` 互斥隔绝输入与输出） |

## 避坑与边界
- **反馈回路绝不能省略 `TG2`**：若反相器 2 输出直接连回反相器 1 输入，`TG1` 打开写入新数据时，新数据与旧反馈值会在同一节点发生 **Drive Contention（驱动冲突）**，导致短路耗电甚至写不进去；加反相控制的 `TG2` 可在写入时自动断开反馈环。
- **晶体管计数口径**：1 个 Inverter = 2T，1 个 Transmission Gate = 2T；评估 1 bit Register 面积时，除 16T 主从核心外，还需计入本地时钟反相器与输出缓冲器（共约 16~20T）。
- **Hold Time 源于开关关断延迟**：它不是抽象协议约定，而是 `TG1` 物理关断耗时导致的窗口；`D` 过早翻转会渗入主级破坏锁存结果。

## 10 秒自测
1. 为什么 Register 在时钟高电平期间不会像 D-Latch 一样随输入 `D` 乱变？
2. 为什么反馈回路必须放一个与 `TG1` 反相控制的 `TG2`？

<details><summary>点击核对要点</summary>
1. 主从结构的 `TG1` 与 `TG3` 永远一开一关，像气闸门一样把输入 `D` 和输出 `Q` 彻底隔开，只在时钟沿交接数据。<br>
2. 避免 **Drive Contention（驱动冲突）**：写入新数据时断开反馈环，防止新数据与反相器 2 输出的旧值在节点上短路打架。
</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 360"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink-2)"/></marker><marker id="arr-b" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--accent)"/></marker></defs><text x="24" y="32" font-size="18" font-weight="bold" style="fill:var(--ink)">D-Latch（电平触发锁存器）的 CMOS 电路级实现</text><rect x="24" y="48" width="672" height="204" rx="10" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.2"/><text x="42" y="130" font-size="16" font-weight="bold" style="fill:var(--ink)">D</text><circle cx="66" cy="124" r="4" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><line x1="70" y1="124" x2="114" y2="124" style="stroke:var(--ink);stroke-width:2"/><polygon points="114,110 154,124 114,138" style="fill:var(--marker);fill-opacity:0.45;stroke:var(--r-causes);stroke-width:1.6"/><polygon points="154,110 114,124 154,138" style="fill:var(--marker);fill-opacity:0.45;stroke:var(--r-causes);stroke-width:1.6"/><circle cx="134" cy="108" r="3.5" style="fill:var(--sheet);stroke:var(--r-causes);stroke-width:1.5"/><text x="134" y="76" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">TG1 入口传输门</text><text x="134" y="96" text-anchor="middle" font-size="14" style="fill:var(--r-causes)">时钟高电平时导通</text><line x1="154" y1="124" x2="260" y2="124" style="stroke:var(--ink);stroke-width:2"/><circle cx="216" cy="124" r="4" style="fill:var(--ink)"/><polygon points="260,104 306,124 260,144" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><circle cx="312" cy="124" r="5" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.8"/><text x="286" y="90" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">反相器 1</text><line x1="317" y1="124" x2="410" y2="124" style="stroke:var(--ink);stroke-width:2"/><text x="364" y="114" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">反相节点</text><polygon points="410,104 456,124 410,144" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><circle cx="462" cy="124" r="5" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.8"/><text x="436" y="90" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">反相器 2</text><line x1="467" y1="124" x2="636" y2="124" style="stroke:var(--ink);stroke-width:2"/><circle cx="524" cy="124" r="4" style="fill:var(--ink)"/><circle cx="640" cy="124" r="4" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><text x="656" y="130" font-size="16" font-weight="bold" style="fill:var(--ink)">Q</text><polyline points="524,124 524,198 390,198" fill="none" style="stroke:var(--accent);stroke-width:2"/><polygon points="350,184 390,198 350,212" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><polygon points="390,184 350,198 390,212" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><circle cx="370" cy="182" r="3.5" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.5"/><polyline points="350,198 216,198 216,133" fill="none" style="stroke:var(--accent);stroke-width:2" marker-end="url(#arr-b)"/><text x="370" y="236" text-anchor="middle" font-size="14" style="fill:var(--accent)">TG2 反馈传输门（时钟低电平时导通，闭合正反馈环锁住状态）</text><rect x="24" y="266" width="328" height="84" rx="8" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.2"/><text x="38" y="291" font-size="15" font-weight="bold" style="fill:var(--ink)">Transmission Gate（传输门）内部</text><text x="38" y="315" font-size="14" style="fill:var(--ink-2)">由 1 个 NMOS 和 1 个 PMOS 并联而成，</text><text x="38" y="336" font-size="14" style="fill:var(--ink-2)">用互补时钟同时控制，高低电平都无损通过。</text><rect x="368" y="266" width="328" height="84" rx="8" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.2"/><text x="382" y="291" font-size="15" font-weight="bold" style="fill:var(--ink)">Inverter（反相器）内部</text><text x="382" y="315" font-size="14" style="fill:var(--ink-2)">上方 PMOS 接电源，下方 NMOS 接地，</text><text x="382" y="336" font-size="14" style="fill:var(--ink-2)">负责翻转电平，两个首尾相连即可记住数据。</text></svg>
<!-- vl-svg-end -->
