---
id: nmxkxxg01szcd
title: L1 Miss 推测唤醒与 Replay 机制
summary: L1 Miss 时撤销推测唤醒，通过流水线 Squash 与 IQ 原地 Replay 恢复依赖指令的正确执行。
tags: [Superscalar, Speculative Wakeup, Replay, IQ]
sourceTopic: mxhl1513ver
sourceTitle: "Unit 10: Superscalar"
sourceQa: mxkxbbhfs82d
sourceThread: mxktwsw3z2vs
createdAt: "2026-12-12T21:42:18.433Z"
updatedAt: "2026-12-12T21:42:18.433Z"
---

## 核心定位

- 因为 90%+ 的访存会命中 L1 Cache，超标量处理器会先按 L1 Hit 延迟做 **Speculative Wakeup（推测唤醒）**，让下游消费者背靠背提前起飞。
- 一旦在 Tag Check 那拍发现 **L1 Miss**，硬件必须立刻拉高 `L1_Miss_Cancel`，一方面**作废流水线里的假执行**，另一方面让 **IQ（Issue Queue）里的指令原地复活（Replay）**，等真正回填后再重来。

## 结构骨架

- **时序触发（Waveform）** -> Load 在 Tag Check 拍判定 L1 Miss，同拍拉高 `L1_Miss_Cancel` 信号广播至流水线与 IQ。
- **数据通路拦截（PRF / Bypass）** -> 对已起飞的假消费者执行 **Kill / Squash**，当场作废并禁止写入 **PRF（Physical Register File，物理寄存器堆）**，防止错误数据落盘。
- **IQ 门级恢复（CAM + Select）** -> 强行斩断操作数就绪位 `R1`（`R_bit`）的自锁，同时清零 `Issued` 位，让该表项「原地复活」重新等待真正 Refill 时的 Tag 广播与 **Select（优先级仲裁树）** 调度。
- **连锁取消（Cascading Replay）** -> 若误发射的 `I2`（如 1 拍加法）已在下一拍通过移位链把结果 Tag（如 `P15`）广播出去并骗醒下游 `I3`，硬件必须把 `I2`、`I3` 等整条受污染链一并取消并原地复活。

## 关键权衡（Tradeoffs）

处理 **Cascading Replay（连锁重放）** 的两种经典硬件方案对比：

| 方案 | 核心机制 | 硬件复杂度 | Miss 时性能代价 |
| :--- | :--- | :--- | :--- |
| **Poison Bit（毒丸传播 / Selective Replay）** | 每条发射指令携带极窄的 **Load Dependency Matrix（依赖掩码矩阵）**，标出直接/间接依赖的在飞 Load；Miss 时仅对挂钩该 Load 的 `I2`、`I3` 同拍发 `Cancel` | 较高（需维护并传播依赖掩码矩阵） | 低（只重放真受影响的指令） |
| **Non-Selective Replay（如 Alpha 21264）** | 不区分依赖关系，把过去 2 拍危险窗口内发射出去的**所有指令**统统 Cancel 重放 | 低（省掉复杂的依赖追踪矩阵） | 较高（误杀无关指令，多浪费发射带宽） |

## 避坑与边界

- **IQ 表项不能一发射就销毁**：只要还处在 Load Tag Check 的危险窗口内，发射后的指令必须保留在 IQ 中（仅标记 `Issued`），否则 L1 Miss 时无法清 `R_bit` / `Issued` 实现「原地复活」。
- **别漏掉 Cascading Replay（连锁骗醒）**：`L1_Miss_Cancel` 不能只盯着 Load 的直接消费者 `I2`；短延迟的 `I2` 可能已经在下一拍把自己的 Tag 广播出去唤醒了 `I3`，必须借助依赖掩码或窗口全清把 `I3` 一并拉回 IQ。

## 10 秒自测

1. Tag Check 发现 L1 Miss 后，`L1_Miss_Cancel` 同时做了哪两件事？
2. 为什么早期 Alpha 21264 宁愿把 2 拍危险窗口内的所有发射指令都重放一遍，也不用 Load Dependency Matrix？

<details><summary>点击核对要点</summary>

1. ① 在流水线里当场 **Kill / Squash** 误发射的假消费者，禁止写 PRF；② 在 IQ 门级电路里斩断 `R1`（`R_bit`）自锁并清 `Issued`，让表项原地复活等待真正回填后 **Replay**。
2. 用 **Non-Selective Replay** 换取电路简洁：省掉了追踪间接依赖链（Cascading Replay）所需的依赖掩码矩阵，代价只是 L1 Miss 这种小概率事件发生时多浪费一点发射带宽。

</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 840 420" xmlns="http://www.w3.org/2000/svg"><defs><marker id="m-r" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,1 L7,4 L0,7 Z" style="fill:var(--r-contrast)"/></marker></defs><text x="14" y="22" font-size="13.5" font-weight="bold" style="fill:var(--ink)">信号 / 流水级</text><text x="251" y="22" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Cycle 1</text><text x="353" y="22" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Cycle 2</text><text x="455" y="22" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Cycle 3</text><text x="557" y="22" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-causes)">Cycle 4 (猜Hit)</text><text x="659" y="22" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">Cycle 5 (Miss!)</text><text x="761" y="22" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ok)">... C100 (回填)</text><rect x="608" y="30" width="102" height="346" style="fill:var(--r-contrast);opacity:0.12"/><line x1="200" y1="30" x2="200" y2="376" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="302" y1="30" x2="302" y2="376" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="404" y1="30" x2="404" y2="376" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="506" y1="30" x2="506" y2="376" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><line x1="608" y1="30" x2="608" y2="376" style="stroke:var(--r-contrast);stroke-width:1.4;stroke-dasharray:4,3"/><line x1="710" y1="30" x2="710" y2="376" style="stroke:var(--ok);stroke-width:1.4;stroke-dasharray:6,3"/><line x1="812" y1="30" x2="812" y2="376" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><text x="14" y="62" font-size="13" font-weight="bold" style="fill:var(--ink)">CLK (时钟)</text><path d="M 200,68 V 44 H 251 V 68 H 302 V 44 H 353 V 68 H 404 V 44 H 455 V 68 H 506 V 44 H 557 V 68 H 608 V 44 H 659 V 68 H 710 V 44 H 761 V 68 H 812" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><text x="14" y="107" font-size="13" font-weight="bold" style="fill:var(--ink)">I1: LD P12</text><text x="14" y="122" font-size="11.5" style="fill:var(--ink-2)">(访存 · 遭遇Miss)</text><polygon points="200,104 206,90 296,90 302,104 296,118 206,118" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="251" y="108" text-anchor="middle" font-size="12" style="fill:var(--ink)">IS (发射)</text><polygon points="302,104 308,90 398,90 404,104 398,118 308,118" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.4"/><text x="353" y="108" text-anchor="middle" font-size="12" style="fill:var(--ink)">RF (读基址)</text><polygon points="404,104 410,90 500,90 506,104 500,118 410,118" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.4"/><text x="455" y="108" text-anchor="middle" font-size="12" style="fill:var(--ink)">AGU (算地址)</text><polygon points="506,104 512,90 602,90 608,104 602,118 512,118" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.4"/><text x="557" y="108" text-anchor="middle" font-size="12" style="fill:var(--ink)">L1 TagCheck</text><polygon points="608,104 614,90 704,90 710,104 704,118 614,118" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:2"/><text x="659" y="108" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-contrast)">L1 MISS!</text><polygon points="710,104 716,90 806,90 812,104 806,118 716,118" style="fill:var(--accent-soft);stroke:var(--ok);stroke-width:1.8"/><text x="761" y="108" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">L2回填→WB</text><text x="14" y="158" font-size="13" font-weight="bold" style="fill:var(--r-causes)">Wakeup_Tag</text><text x="14" y="173" font-size="11.5" style="fill:var(--ink-2)">(广播总线)</text><line x1="200" y1="156" x2="506" y2="156" style="stroke:var(--ink-3);stroke-width:1.4"/><polygon points="506,156 512,143 602,143 608,156 602,169 512,169" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.8"/><text x="557" y="160" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ink)">推测广播 P12</text><line x1="608" y1="156" x2="710" y2="156" style="stroke:var(--ink-3);stroke-width:1.4"/><polygon points="710,156 716,143 806,143 812,156 806,169 716,169" style="fill:var(--accent-soft);stroke:var(--ok);stroke-width:1.8"/><text x="761" y="160" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">真正广播 P12</text><text x="14" y="208" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">L1_Miss_Cancel</text><text x="14" y="223" font-size="11.5" style="fill:var(--ink-2)">(全局取消信号)</text><path d="M 200,218 H 612 V 196 H 706 V 218 H 812" style="fill:none;stroke:var(--r-contrast);stroke-width:2.4"/><text x="659" y="191" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--r-contrast)">1 (拍下Cancel!)</text><text x="14" y="258" font-size="13" font-weight="bold" style="fill:var(--ink)">I2.R1_bit</text><text x="14" y="273" font-size="11.5" style="fill:var(--ink-2)">(IQ里P12就绪位)</text><path d="M 200,268 H 516 V 246 H 616 V 268 H 718 V 246 H 812" style="fill:none;stroke:var(--r-causes);stroke-width:2.2"/><text x="564" y="242" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--r-causes)">1 (被骗)</text><text x="664" y="264" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--r-contrast)">强行清 0!</text><text x="764" y="242" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--ok)">再次置 1</text><text x="14" y="310" font-size="13" font-weight="bold" style="fill:var(--ink)">I2: ADD P15</text><text x="14" y="325" font-size="11.5" style="fill:var(--ink-2)">(消费者 · 等P12)</text><polygon points="200,308 206,294 500,294 506,308 500,322 206,322" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.3;stroke-dasharray:4,3"/><text x="353" y="312" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">在 IQ 中等待 P12</text><polygon points="506,308 512,294 602,294 608,308 602,322 512,322" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.8"/><text x="557" y="312" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ink)">IS (误发射!)</text><polygon points="608,308 614,294 704,294 710,308 704,322 614,322" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:2"/><text x="659" y="312" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-contrast)">RF → KILL ✕</text><polygon points="710,308 716,294 806,294 812,308 806,322 716,322" style="fill:var(--accent-soft);stroke:var(--ok);stroke-width:1.8"/><text x="761" y="312" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">Replay IS!</text><text x="14" y="358" font-size="13" font-weight="bold" style="fill:var(--ink)">PRF / Bypass</text><line x1="200" y1="356" x2="608" y2="356" style="stroke:var(--ink-3);stroke-width:1.3"/><rect x="612" y="342" width="94" height="26" rx="3" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.6"/><text x="659" y="359" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--r-contrast)">禁写PRF/屏蔽</text><rect x="714" y="342" width="94" height="26" rx="3" style="fill:var(--accent-soft);stroke:var(--ok);stroke-width:1.5"/><text x="761" y="359" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--ok)">正常读数执行</text><path d="M 622,218 V 244" style="fill:none;stroke:var(--r-contrast);stroke-width:1.6;stroke-dasharray:3,2" marker-end="url(#m-r)"/><path d="M 696,218 V 292" style="fill:none;stroke:var(--r-contrast);stroke-width:1.6;stroke-dasharray:3,2" marker-end="url(#m-r)"/><text x="420" y="402" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">本质：L1 Miss 时 I2 只是白跑了一拍 IS/RF，被 Cancel 瞬间撤销并退回 IQ 原地等真正回填，绝不污染架构状态</text></svg>
<!-- vl-svg-end -->
