---
id: nmxgwhhfta9lv
title: 3-to-1 MUX 级联时序与 PassB 权衡
summary: 用非对称 MUX 级联隐藏关键路径延迟，并与零开销的 ALU PassB 方案对比硬件权衡。
tags: [Datapath, Critical Path, MUX Restructuring, Single-Cycle CPU]
sourceTopic: mxbjd0hcwtp
sourceTitle: "Unit 4: datapath"
sourceQa: mxgwcyl2z07r
sourceThread: mxgvn9enq6ij
createdAt: "2026-12-10T01:50:49.481Z"
updatedAt: "2026-12-10T01:50:49.481Z"
---

## 核心定位

在单周期 CPU（Single-Cycle CPU）中为 ALU A 口接入常数 `0` 时，通过 **Timing-Driven Restructuring（时序驱动重构）** 可将新增 MUX 级数隐藏在非关键路径中；但工程上仍优先采用 **`PassB`** 以避免多余的硬件开销。

## 结构骨架

- **信号到达时间分级（Arrival Time）**
  - **Early-Arriving Signals（早到信号）**：`PC`、常数 `0`（时钟沿刚过即准备就绪）。
  - **Late-Arriving Signal（晚到信号）**：`Reg[rs1]`（在 `lw` 等关键路径上需串联经过 `IMEM` $\rightarrow$ `RegFile`，最晚到达）。
- **非对称 3-to-1 MUX 级联（Asymmetric Cascade）**
  - **Stage 1（藏在非关键路径）**：先用 1 级 `2-to-1 MUX` 在早到的 `PC` 与 `0` 之间预选。
  - **Stage 2（留在关键路径末端）**：再用第 2 级 `2-to-1 MUX` 在「Stage 1 输出」与最晚到的 `Reg[rs1]` 之间选择。
  - **时序效果**：关键路径上的 `Reg[rs1]` 仍只经过 1 级 MUX，几乎不增加逻辑级数延迟。
- **零开销替代方案（`PassB`）**
  - 直接复用 `ALUSel[3:0]` 的空闲编码与 ALU 现有输出 MUX，无需改动 `ASel`。

## 关键权衡（Tradeoffs）

| 方案 | 控制信号 | 面积 / 功耗开销 | Critical Path（关键路径）延迟 |
| :--- | :--- | :--- | :--- |
| 常规 3-to-1 MUX | +1 bit | +1 组 32-bit 2-to-1 MUX | 变慢（关键路径多 1 级逻辑） |
| 非对称级联 3-to-1 MUX | +1 bit | +1 组 32-bit 2-to-1 MUX | 几乎不变（多余级数被藏掉） |
| ALU `PassB`（推荐） | 0 新增 | 0 新增（复用现有 MUX） | 0 新增 |

## 避坑与边界

- **误区 1：把 2-to-1 扩成 3-to-1 MUX 一定会拉长关键路径**。未必——只要按到达时间把最晚到的 `Reg[rs1]` 放到最后一级，就能把多出的一级藏在早到信号侧（综合工具中经典的 **Timing-Driven Restructuring**）。
- **误区 2：藏住延迟后就「只多花 1 bit 控制信号」**。漏算了数据通路硬件：即便不拖慢关键路径，仍多出一整组 **32-bit 2-to-1 MUX 的面积与功耗**；能靠 `PassB` 实现「零面积 + 零控制位 + 零延迟」时，绝不额外加硬件。

## 10 秒自测

1. 非对称级联 3-to-1 MUX 时，为什么必须把 `PC` 和 `0` 放在第一级，而把 `Reg[rs1]` 留在最后一级？

<details><summary>点击核对要点</summary>`PC` 和 `0` 是早到信号，提前选完不占关键路径；`Reg[rs1]` 需经 `IMEM` 和 `RegFile` 最晚到达，放在最后一级才能保证关键路径上只多过 1 级 MUX。</details>

2. 既然非对称级联已经能藏住关键路径延迟，为什么工程上还是优先选 `PassB`？

<details><summary>点击核对要点</summary>`PassB` 直接复用 `ALUSel[3:0]` 空闲编码和 ALU 现有输出 MUX，做到零面积、零控制位、零延迟；而非对称 3-to-1 MUX 仍白多了一组 32-bit 2-to-1 MUX 的面积/功耗与 1 bit 控制信号。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 860 378" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr" viewBox="0 0 10 10" refX="8.5" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink)"/></marker><marker id="arr-ctrl" viewBox="0 0 10 10" refX="8.5" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--accent)"/></marker><marker id="arr-red" viewBox="0 0 10 10" refX="8.5" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--r-contrast)"/></marker></defs><text x="18" y="26" font-size="15" font-weight="bold" style="fill:var(--ink)">把 ASel 扩成 3-to-1 MUX 的三种硬件搭法：Critical Path 到底会不会变慢？</text><rect x="16" y="44" width="266" height="320" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.4"/><text x="149" y="67" font-size="14" font-weight="bold" text-anchor="middle" style="fill:var(--ink)">① 扁平单级 3-to-1 MUX</text><text x="149" y="86" font-size="12.5" text-anchor="middle" style="fill:var(--r-causes)">单级门延迟变大（Fan-in 变大）</text><text x="28" y="124" font-size="12" font-weight="bold" style="fill:var(--r-causes)">Reg[rs1] (晚到)</text><path d="M 28,130 H 124" style="fill:none;stroke:var(--r-causes);stroke-width:2.2" marker-end="url(#arr)"/><text x="28" y="162" font-size="12" style="fill:var(--ink-2)">PC (早到)</text><path d="M 28,168 H 124" style="fill:none;stroke:var(--ink-3);stroke-width:1.6" marker-end="url(#arr)"/><text x="28" y="200" font-size="12" style="fill:var(--ink-2)">32'd0 (早到)</text><path d="M 28,206 H 124" style="fill:none;stroke:var(--ink-3);stroke-width:1.6" marker-end="url(#arr)"/><polygon points="126,112 166,128 166,208 126,224" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><text x="133" y="134" font-size="11.5" style="fill:var(--ink)">00</text><text x="133" y="172" font-size="11.5" style="fill:var(--ink)">01</text><text x="133" y="210" font-size="11.5" style="fill:var(--ink)">10</text><path d="M 146,248 V 218" stroke-dasharray="5,4" style="fill:none;stroke:var(--accent);stroke-width:1.6" marker-end="url(#arr-ctrl)"/><text x="146" y="264" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--accent)">ASel[1:0] (2b)</text><path d="M 166,168 H 256" style="fill:none;stroke:var(--r-causes);stroke-width:2.2" marker-end="url(#arr)"/><text x="214" y="158" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--ink)">ALU Port A</text><line x1="28" y1="280" x2="270" y2="280" style="stroke:var(--rule);stroke-width:1"/><text x="28" y="302" font-size="12.5" style="fill:var(--ink)">3 路输入并到同一个输出节点</text><text x="28" y="323" font-size="12.5" style="fill:var(--ink-2)">Fan-in 从 2→3，输出寄生电容变大</text><text x="28" y="345" font-size="12.5" font-weight="bold" style="fill:var(--r-causes)">→ Critical Path 单级延迟变慢</text><rect x="298" y="44" width="266" height="320" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.4"/><text x="431" y="67" font-size="14" font-weight="bold" text-anchor="middle" style="fill:var(--ink)">② 普通级联（Reg[rs1] 在前）</text><text x="431" y="86" font-size="12.5" text-anchor="middle" style="fill:var(--r-contrast)">Critical Path 多串联一整级 MUX</text><text x="310" y="128" font-size="12" font-weight="bold" style="fill:var(--r-contrast)">Reg[rs1]</text><path d="M 310,134 H 382" style="fill:none;stroke:var(--r-contrast);stroke-width:2.4" marker-end="url(#arr-red)"/><text x="310" y="160" font-size="12" style="fill:var(--ink-2)">PC</text><path d="M 310,166 H 382" style="fill:none;stroke:var(--ink-3);stroke-width:1.6" marker-end="url(#arr)"/><polygon points="384,118 416,129 416,171 384,182" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.8"/><text x="392" y="139" font-size="11.5" style="fill:var(--ink)">0</text><text x="392" y="170" font-size="11.5" style="fill:var(--ink)">1</text><text x="400" y="112" font-size="11" text-anchor="middle" style="fill:var(--ink-2)">MUX 1</text><path d="M 400,248 V 178" stroke-dasharray="5,4" style="fill:none;stroke:var(--accent);stroke-width:1.6" marker-end="url(#arr-ctrl)"/><text x="400" y="264" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--accent)">ASel[0]</text><path d="M 416,150 H 435 V 160 H 454" style="fill:none;stroke:var(--r-contrast);stroke-width:2.4" marker-end="url(#arr-red)"/><text x="414" y="188" font-size="12" style="fill:var(--ink-2)">32'd0</text><path d="M 414,194 H 454" style="fill:none;stroke:var(--ink-3);stroke-width:1.6" marker-end="url(#arr)"/><polygon points="456,144 488,155 488,197 456,208" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.8"/><text x="464" y="165" font-size="11.5" style="fill:var(--ink)">0</text><text x="464" y="196" font-size="11.5" style="fill:var(--ink)">1</text><text x="472" y="138" font-size="11" text-anchor="middle" style="fill:var(--ink-2)">MUX 2</text><path d="M 472,248 V 204" stroke-dasharray="5,4" style="fill:none;stroke:var(--accent);stroke-width:1.6" marker-end="url(#arr-ctrl)"/><text x="472" y="264" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--accent)">ASel[1]</text><path d="M 488,176 H 552" style="fill:none;stroke:var(--r-contrast);stroke-width:2.4" marker-end="url(#arr-red)"/><text x="522" y="166" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--ink)">Port A</text><line x1="310" y1="280" x2="552" y2="280" style="stroke:var(--rule);stroke-width:1"/><text x="310" y="302" font-size="12.5" style="fill:var(--ink)">Reg[rs1] 经过 RegFile 最晚到</text><text x="310" y="323" font-size="12.5" style="fill:var(--ink-2)">却要连续穿过 MUX 1 和 MUX 2</text><text x="310" y="345" font-size="12.5" font-weight="bold" style="fill:var(--r-contrast)">→ Critical Path 多一整级延迟</text><rect x="580" y="44" width="264" height="320" rx="6" style="fill:var(--paper);stroke:var(--ok);stroke-width:1.6"/><text x="712" y="67" font-size="14" font-weight="bold" text-anchor="middle" style="fill:var(--ink)">③ 非对称级联（晚到放后级）</text><text x="712" y="86" font-size="12.5" font-weight="bold" text-anchor="middle" style="fill:var(--ok)">Critical Path 仍只过 1 级 MUX!</text><text x="592" y="134" font-size="12" font-weight="bold" style="fill:var(--ink)">Reg[rs1] (晚到)</text><path d="M 592,142 H 734" style="fill:none;stroke:var(--marker);stroke-width:7;opacity:0.65"/><path d="M 592,142 H 734" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr)"/><text x="592" y="178" font-size="12" style="fill:var(--ok)">PC (早到)</text><path d="M 592,184 H 654" style="fill:none;stroke:var(--ok);stroke-width:1.6" marker-end="url(#arr)"/><text x="592" y="210" font-size="12" style="fill:var(--ok)">32'd0 (早到)</text><path d="M 592,216 H 654" style="fill:none;stroke:var(--ok);stroke-width:1.6" marker-end="url(#arr)"/><polygon points="656,168 688,179 688,221 656,232" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.8"/><text x="664" y="189" font-size="11.5" style="fill:var(--ink)">0</text><text x="664" y="220" font-size="11.5" style="fill:var(--ink)">1</text><text x="672" y="162" font-size="11" text-anchor="middle" style="fill:var(--ok)">MUX 1</text><path d="M 672,250 V 228" stroke-dasharray="5,4" style="fill:none;stroke:var(--accent);stroke-width:1.6" marker-end="url(#arr-ctrl)"/><text x="672" y="264" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--accent)">ASel[0]</text><path d="M 688,200 H 712 V 174 H 734" style="fill:none;stroke:var(--ok);stroke-width:1.6" marker-end="url(#arr)"/><polygon points="736,126 768,137 768,179 736,190" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><text x="744" y="147" font-size="11.5" font-weight="bold" style="fill:var(--ink)">0</text><text x="744" y="178" font-size="11.5" style="fill:var(--ink)">1</text><text x="752" y="120" font-size="11" text-anchor="middle" style="fill:var(--ink)">MUX 2</text><path d="M 752,250 V 186" stroke-dasharray="5,4" style="fill:none;stroke:var(--accent);stroke-width:1.6" marker-end="url(#arr-ctrl)"/><text x="752" y="264" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--accent)">ASel[1]</text><path d="M 768,158 H 832" style="fill:none;stroke:var(--marker);stroke-width:7;opacity:0.65"/><path d="M 768,158 H 832" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr)"/><text x="802" y="148" font-size="12" font-weight="bold" text-anchor="middle" style="fill:var(--ink)">Port A</text><line x1="592" y1="280" x2="832" y2="280" style="stroke:var(--rule);stroke-width:1"/><text x="592" y="302" font-size="12.5" style="fill:var(--ink)">MUX 1 提前选好 PC / 0 等着</text><text x="592" y="323" font-size="12.5" font-weight="bold" style="fill:var(--ok)">Reg[rs1] 只过 1 级，延迟藏掉了!</text><text x="592" y="345" font-size="12.5" style="fill:var(--ink-2)">但仍多花 32-bit MUX + 1b 控制</text></svg>
<!-- vl-svg-end -->
