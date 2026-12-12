---
id: nmxkx54p02ixo
title: 提前唤醒（Wakeup）与 Bypass 时序
summary: 用 Tag 移位链提前唤醒依赖指令，配合 Bypass MUX 直接截胡结果，实现固定延迟指令的零气泡背靠背执行。
tags: [Superscalar, Wakeup, Bypass, 时序波形]
sourceTopic: mxhl1513ver
sourceTitle: "Unit 10: Superscalar"
sourceQa: mxkunt0kcdbs
sourceThread: mxktwsw3z2vs
createdAt: "2026-12-12T21:20:17.412Z"
updatedAt: "2026-12-12T21:20:17.412Z"
---

## 核心定位

在乱序超标量处理器（Out-of-Order Superscalar）中，如果等前一条指令把结果写进 `PRF（物理寄存器堆）` 才去唤醒后一条依赖指令，流水线中间会白白空出好几拍气泡（Bubble）。

**提前唤醒（Early/Speculative Wakeup）+ Bypass（旁路前递）** 的本质是「打时间差」：利用已知的执行延迟，在结果算出来之前就提前广播 `Dst_Tag`，让依赖指令卡着点完成 `IS`（发射）和 `RF`（读寄存器），刚好在 `EX` 入口通过 `Bypass MUX` 截胡刚算完的新结果，实现 **Back-to-Back（背靠背、零气泡）** 衔接。

## 结构骨架

### 1. 通用法则：移位链级数 = 指令延迟 $L$
- **延迟对齐**：后一条指令从被唤醒到站上 ALU 输入口固定需要走 `IS` + `RF` 共 2 拍（实际看流水线级数对齐）。
- **Tag Shift Register（标签移位寄存器）**：指令发射（`IS`）时把目的寄存器标签 `Dst_Tag` 塞进移位链，每拍右移一格；经过 $L$ 拍移出链尾并广播给 `IQ（发射队列）` 的 CAM。
- **特例验证**：
  - **3 拍 `MUL`**：移位链 3 格，`C1` 载入 $\rightarrow$ `C4` 广播唤醒 $\rightarrow$ `I1` 在 `C5` 算完、`I2` 在 `C6` 零气泡开算。
  - **1 拍 `ADD`**：移位链 1 格，`C1` 载入 $\rightarrow$ `C2` 立刻广播唤醒 $\rightarrow$ `I1` 在 `C3` 算完、`I2` 在 `C4` 零气泡接上。

### 2. 真实时序波形（3 拍 `MUL` + 依赖 `ADD`）
指令序列：`I1: MUL P12, P1, P2` $\rightarrow$ `I2: ADD P15, P12, P5`

| 周期 | `I1` (`MUL P12`) | Shift Reg / Wakeup | `I2` (`ADD P15, P12, P5`) | 关键硬件动作 |
|---|---|---|---|---|
| **C1** | `IS`（发射） | `Shift_Reg[0] ← P12` | 在 IQ 等 `P12` (`R1=0`) | `I1` 发射同时把 `P12` 塞进移位链第 1 格 |
| **C2** | `RF`（读 `P1, P2`） | `Shift_Reg[1] ← P12` | 在 IQ 等 `P12` | `P12` 随上升沿右移一格 |
| **C3** | `EX1`（乘法第 1 拍） | `Shift_Reg[2] ← P12` | 在 IQ 等 `P12` | `P12` 移到移位链最后一格 |
| **C4** | `EX2`（乘法第 2 拍） | **`Wakeup_Tag = P12`** | **`IS`（唤醒 + Select）** | 链尾提前广播 `P12` $\rightarrow$ IQ CAM 命中 $\rightarrow$ `R1` 翻 `1` $\rightarrow$ 同拍被 Select 选中 |
| **C5** | **`EX3`（出结果）** | 空闲 | **`RF`（读 PRF）** | `I2` 读出 `P5`；因 `P12` 尚未写回 PRF，控制逻辑拉高 `BypassSel=1` |
| **C6** | `WB`（写回 PRF） | 空闲 | **`EX1`（ALU 开算）** | **Bypass MUX** 直接把 `I1` 刚吐出的 `Res(P12)` 截胡送进 `I2` 的 ALU；`I1` 同时顺手写回 `PRF[P12]` |

## 关键权衡（Tradeoffs）

| 方案 | 唤醒时机 | 延迟 / 气泡 | 硬件开销与复杂度 |
|---|---|---|---|
| **提前唤醒 + Bypass（Tag Shift Reg）** | `I1` 算完前提前广播 `Tag` | **零气泡**（Back-to-Back） | 需为不同延迟功能单元配移位链，并构建复杂的 `Bypass` 转发网络与控制逻辑 |
| **保守唤醒（等 `WB` 后唤醒）** | `I1` 写回 `PRF` 后广播 | 多出 `IS` + `RF` 拍气泡（性能损失大） | 无需提前预测延迟，大幅减少或省去跨级 Bypass 网络 |

## 避坑与边界

- **为什么 `C5` 读 PRF 不会把旧值送进 `I2`？**：`C5` 时 `I1` 还在 `EX3`，`PRF[P12]` 里确实还是旧值（脏数据）。但 `I2` 在 `C5` 只是顺便从 PRF 读出另一个已就绪操作数 `P5`，同时控制逻辑会拉高 `BypassSel=1`；到了 `C6` 进入 ALU 前，`Bypass MUX` 会直接扔掉 PRF 读出的 `P12` 旧值，把 `I1` 从 `EX3` 刚吐出的新结果截胡送进去。
- **为什么 `I1` 到了 `C6` 还要多此一举做 `WB` 写进 PRF？**：Bypass 只能保这一拍的「急诊」；更晚发射的指令如果也要用 `P12`，就必须从 `PRF[P12]` 里读到正式存档的新值。
- **适用前提是「固定延迟」**：移位链本质上是按固定拍数定时广播，只适用于 `ADD`、`MUL` 这类延迟确定的指令（像 `Load` 这种会 Cache Miss 的变长延迟指令，若也提前唤醒就必须配合取消/重发机制）。

## 10 秒自测

1. 如果把 `I1` 换成 **1 拍延迟的 `ADD`**，`I1` 在 `C1` 发射，那么 `Wakeup_Tag` 应该在哪一拍广播？`I2` 最早哪一拍能开始 `EX1`？
<details><summary>点击核对要点</summary>移位链只需 1 格：`C1` 载入，**`C2` 立刻广播唤醒 `I2`**（`I2` 在 `C2` 完成 `IS`，`C3` 走 `RF`），`I1` 在 `C3` 算完，**`I2` 在 `C4` 直接通过 Bypass 开始 `EX1`**，全程零气泡。</details>

2. 在 3 拍 `MUL` 的波形中，`C4` 时 `I1` 还没算完乘法，为什么就能把 `I2` 在 IQ 里的就绪位 `R1` 翻成 `1` 并选中发射？
<details><summary>点击核对要点</summary>因为 `I2` 被选中发射后还要经过 `C5` 的 `RF` 拍才能到达 `C6` 的 ALU 输入口；而 `I1` 会在 `C5` 结束时算出结果，正好在 `C6` 通过 `Bypass MUX` 严丝合缝地喂给 `I2`，所以不需要等 `I1` 算完才唤醒。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 840 455" xmlns="http://www.w3.org/2000/svg"><defs><marker id="a-o" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,1 L7,4 L0,7 Z" style="fill:var(--r-causes)"/></marker><marker id="a-g" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,1 L7,4 L0,7 Z" style="fill:var(--ok)"/></marker></defs><text x="14" y="22" font-size="14" font-weight="bold" style="fill:var(--ink)">信号 / 流水级</text><text x="251" y="22" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Cycle 1</text><text x="353" y="22" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Cycle 2</text><text x="455" y="22" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Cycle 3</text><text x="557" y="22" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--r-causes)">Cycle 4 (唤醒)</text><text x="659" y="22" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Cycle 5</text><text x="761" y="22" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ok)">Cycle 6 (接力)</text><rect x="506" y="30" width="102" height="372" style="fill:var(--marker);opacity:0.16"/><line x1="200" y1="30" x2="200" y2="402" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="302" y1="30" x2="302" y2="402" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="404" y1="30" x2="404" y2="402" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="506" y1="30" x2="506" y2="402" style="stroke:var(--r-causes);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="608" y1="30" x2="608" y2="402" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="710" y1="30" x2="710" y2="402" style="stroke:var(--ok);stroke-width:1.4;stroke-dasharray:4,3"/><line x1="812" y1="30" x2="812" y2="402" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><text x="14" y="62" font-size="13" font-weight="bold" style="fill:var(--ink)">CLK (时钟)</text><path d="M 200,68 V 44 H 251 V 68 H 302 V 44 H 353 V 68 H 404 V 44 H 455 V 68 H 506 V 44 H 557 V 68 H 608 V 44 H 659 V 68 H 710 V 44 H 761 V 68 H 812" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><text x="14" y="107" font-size="13" font-weight="bold" style="fill:var(--ink)">I1: MUL P12</text><text x="14" y="122" font-size="11.5" style="fill:var(--ink-2)">(生产者 · 3拍)</text><polygon points="200,104 206,90 296,90 302,104 296,118 206,118" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="251" y="108" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">IS (发射)</text><polygon points="302,104 308,90 398,90 404,104 398,118 308,118" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.4"/><text x="353" y="108" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">RF (读P1,P2)</text><polygon points="404,104 410,90 500,90 506,104 500,118 410,118" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.4"/><text x="455" y="108" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">EX1</text><polygon points="506,104 512,90 602,90 608,104 602,118 512,118" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.4"/><text x="557" y="108" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">EX2</text><polygon points="608,104 614,90 704,90 710,104 704,118 614,118" style="fill:var(--accent-soft);stroke:var(--ok);stroke-width:1.8"/><text x="659" y="108" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">EX3 (出结果)</text><polygon points="710,104 716,90 806,90 812,104 806,118 716,118" style="fill:var(--paper);stroke:var(--ink-2);stroke-width:1.4"/><text x="761" y="108" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">WB (写PRF)</text><text x="14" y="154" font-size="13" font-weight="bold" style="fill:var(--ink)">Shift_Reg[0]</text><text x="14" y="169" font-size="11.5" style="fill:var(--ink-2)">(移位链第1格)</text><polygon points="200,152 206,139 296,139 302,152 296,165 206,165" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><text x="251" y="156" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">载入 P12</text><line x1="302" y1="152" x2="812" y2="152" style="stroke:var(--ink-3);stroke-width:1.4"/><text x="14" y="200" font-size="13" font-weight="bold" style="fill:var(--ink)">Shift_Reg[1]</text><text x="14" y="215" font-size="11.5" style="fill:var(--ink-2)">(移位链第2格)</text><line x1="200" y1="198" x2="302" y2="198" style="stroke:var(--ink-3);stroke-width:1.4"/><polygon points="302,198 308,185 398,185 404,198 398,211 308,211" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><text x="353" y="202" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">P12</text><line x1="404" y1="198" x2="812" y2="198" style="stroke:var(--ink-3);stroke-width:1.4"/><text x="14" y="246" font-size="13" font-weight="bold" style="fill:var(--ink)">Shift_Reg[2]</text><text x="14" y="261" font-size="11.5" style="fill:var(--ink-2)">(移位链第3格)</text><line x1="200" y1="244" x2="404" y2="244" style="stroke:var(--ink-3);stroke-width:1.4"/><polygon points="404,244 410,231 500,231 506,244 500,257 410,257" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><text x="455" y="248" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">P12</text><line x1="506" y1="244" x2="812" y2="244" style="stroke:var(--ink-3);stroke-width:1.4"/><text x="14" y="292" font-size="13" font-weight="bold" style="fill:var(--r-causes)">Wakeup_Tag</text><text x="14" y="307" font-size="11.5" style="fill:var(--ink-2)">(广播给IQ CAM)</text><line x1="200" y1="290" x2="506" y2="290" style="stroke:var(--ink-3);stroke-width:1.4"/><polygon points="506,290 512,277 602,277 608,290 602,303 512,303" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:2"/><text x="557" y="294" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">广播 P12!</text><line x1="608" y1="290" x2="812" y2="290" style="stroke:var(--ink-3);stroke-width:1.4"/><text x="14" y="338" font-size="13" font-weight="bold" style="fill:var(--ink)">I2.R1_bit</text><text x="14" y="353" font-size="11.5" style="fill:var(--ink-2)">(IQ里P12就绪位)</text><path d="M 200,348 H 518 V 326 H 812" style="fill:none;stroke:var(--r-causes);stroke-width:2.2"/><text x="350" y="344" font-size="12" style="fill:var(--ink-2)">0 (等待 P12)</text><text x="530" y="322" font-size="12" font-weight="bold" style="fill:var(--r-causes)">1 (CAM 命中立刻置 1)</text><text x="14" y="384" font-size="13" font-weight="bold" style="fill:var(--ink)">I2: ADD P15</text><text x="14" y="399" font-size="11.5" style="fill:var(--ink-2)">(消费者 · 等P12)</text><polygon points="200,382 206,368 500,368 506,382 500,396 206,396" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.3;stroke-dasharray:4,3"/><text x="353" y="386" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">在 IQ 中等待 P12</text><polygon points="506,382 512,368 602,368 608,382 602,396 512,396" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.8"/><text x="557" y="386" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">IS (唤醒+选中)</text><polygon points="608,382 614,368 704,368 710,382 704,396 614,396" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="659" y="386" text-anchor="middle" font-size="12" style="fill:var(--ink)">RF (Bypass=1)</text><polygon points="710,382 716,368 806,368 812,382 806,396 716,396" style="fill:var(--accent-soft);stroke:var(--ok);stroke-width:2"/><text x="761" y="386" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">EX1 (直通算!)</text><path d="M 292,163 L 312,183" style="fill:none;stroke:var(--r-causes);stroke-width:1.5;stroke-dasharray:3,2" marker-end="url(#a-o)"/><path d="M 394,209 L 414,229" style="fill:none;stroke:var(--r-causes);stroke-width:1.5;stroke-dasharray:3,2" marker-end="url(#a-o)"/><path d="M 496,255 L 516,275" style="fill:none;stroke:var(--r-causes);stroke-width:1.5;stroke-dasharray:3,2" marker-end="url(#a-o)"/><path d="M 702,118 Q 726,240 714,365" style="fill:none;stroke:var(--ok);stroke-width:2" marker-end="url(#a-g)"/><rect x="598" y="414" width="226" height="28" rx="4" style="fill:var(--paper);stroke:var(--ok);stroke-width:1.4"/><text x="711" y="432" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">C5出结果 → C6直接算：0 气泡接力!</text><text x="14" y="432" font-size="12.5" style="fill:var(--ink-2)">规律：移位链级数 (3格) = 执行延迟 (3拍)，自动抵消消费者的 IS + RF 开销</text></svg>
<!-- vl-svg-end -->
