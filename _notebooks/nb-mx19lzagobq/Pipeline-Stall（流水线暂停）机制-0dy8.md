---
id: nmx5jgpar0dy8
title: Pipeline Stall（流水线暂停）机制
summary: 通过冻结停滞点上游寄存器并在下游切口塞入 NOP 气泡，在流水线冒险或长延迟时暂停推进、保证指令执行正确性。
tags: [Pipeline, "Stall & Bubble", Data Hazard]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx5jd76yzl0k
sourceThread: mx57abouuvo6
createdAt: "2026-12-02T03:00:50.067Z"
updatedAt: "2026-12-02T03:00:50.067Z"
---

## 核心定位

当流水线遇到 **Data Hazard（数据冒险）** 或长延迟事件（如 Page Table Walker 查页表）时，未就绪指令若继续推进会算错或写脏寄存器。**Pipeline Stall（流水线暂停）**的本质不是「全线清零杀掉」，而是**按暂停键将流水线一分为二**：上游原地保活、切口插入气泡、更下游继续排空。

## 结构骨架

- **核心铁律（一分为二）**
  - **停滞点及上游 -> Freeze（冻结）**：将对应 `PC` 与流水线寄存器的写使能设为 `EN = ~stall`（等价于旧输出 `Q` 绕回输入 `D`）。`stall = 1` 时无论时钟如何跳变，寄存器锁死旧值，指令一条不丢。
  - **紧邻下游切口 -> Inject Bubble（塞入 NOP 气泡）**：向停滞点右侧第一个流水线寄存器写入 NOP，阻断未就绪指令溜进下一级。
  - **更下游阶段 -> Drain（照常推进）**：已在停滞点之后的更老指令不受冻结影响，继续执行并正常写回退休。
- **两个典型切分映射**

| 停滞点 & 场景 | 上游冻结（`EN = 0`） | 切口塞 NOP | 更下游照常推进 |
| :--- | :--- | :--- | :--- |
| **MEM 阶段**（如查页表耗时 $30$ 拍） | `PC`、`IF/ID`、`ID/EX`、`EX/MEM` | `MEM/WB` | 已在 `WB` 的更老指令 |
| **ID 阶段**（**Load-Use Data Hazard**：`lw` 在 EX，`add` 在 ID） | `PC`、`IF/ID` | `ID/EX` | `EX`、`MEM`、`WB`（让 `lw` 继续读出数据） |

- **性能代价**：停顿 $N$ 拍期间瞬时 `IPC = 0`，直接拉高有效 `CPI`；当延迟结束、回填完成并拉低 `stall = 0` 后，上游无缝解冻继续流动。

## 关键权衡（Tradeoffs）

| 机制 | 硬件动作 | 典型用途 | 核心代价 |
| :--- | :--- | :--- | :--- |
| **Stall（暂停 + 塞气泡）** | 上游 `EN = 0` 锁存旧值，切口注 NOP | 数据依赖等待、访存/页表长延迟 | 指令不丢失不重取，但直接损失周期、拉高 `CPI` |
| **Flush（冲刷 / 清零）** | 直接清空错误路径上的流水线寄存器 | 分支预测错误等需丢弃指令的场景 | 丢弃已取指令，需重新取指 |

## 避坑与边界

- **误区 1：把 Stall 理解成「清空整条流水线」**：Stall 靠 `EN = ~stall` 保持上游状态，绝不清除上游指令；否则解冻后程序就丢指令了。
- **误区 2：停在 ID 阶段时把更下游也冻住**：在 Load-Use 场景下，如果把 `EX/MEM` 也冻住，前一条 `lw` 就无法进入 MEM 读出数据，流水线会陷入死锁。
- **误区 3：只冻结上游、漏塞 NOP 气泡**：若不在切口注入 NOP，未拿到数据的指令（如 MEM 阶段的 `lw`）会在下一拍带着脏数据或旧数据溜进下游写坏寄存器。

## 10 秒自测

1. 当 MEM 阶段的 `lw` 触发 `stall = 1` 持续 30 拍时，哪些寄存器冻结、哪里塞 NOP、已在 WB 的指令会怎样？
<details><summary>点击核对要点</summary>`PC`、`IF/ID`、`ID/EX`、`EX/MEM` 全部冻结（`EN = 0`）；`MEM/WB` 塞入 NOP 气泡防止未就绪的 `lw` 溜进 WB 写脏寄存器；原本已在 WB 的更老指令不受影响，正常写回退休。</details>

2. Load-Use Data Hazard（`lw` 在 EX，`add` 在 ID）时，停滞点在 ID 阶段，该如何切分流水线？
<details><summary>点击核对要点</summary>冻结 `PC` 和 `IF/ID`（让 `add` 留在 ID 多等 1 拍），向 `ID/EX` 塞入 NOP 气泡；`EX`、`MEM`、`WB` 里的更老指令（含 `lw`）照常推进把数据读出来。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 350" xmlns="http://www.w3.org/2000/svg"><defs><marker id="s-ink" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink-2)"/></marker><marker id="s-blue" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--accent)"/></marker><marker id="s-org" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--r-causes)"/></marker><marker id="s-red" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--r-contrast)"/></marker></defs><rect x="10" y="14" width="286" height="164" rx="10" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6;stroke-dasharray:5 3"/><text x="153" y="36" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--accent)">上游全部冻结（EN = 0）：原地保住指令</text><rect x="20" y="54" width="42" height="86" rx="6" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.8"/><text x="41" y="92" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">PC</text><text x="41" y="114" text-anchor="middle" font-size="11.5" style="fill:var(--accent)">锁死</text><path d="M 62 97 L 78 97" fill="none" stroke-width="1.8" style="stroke:var(--ink-2)" marker-end="url(#s-ink)"/><rect x="82" y="54" width="48" height="86" rx="6" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.8"/><text x="106" y="92" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">IF/ID</text><text x="106" y="114" text-anchor="middle" font-size="11.5" style="fill:var(--accent)">锁死</text><path d="M 130 97 L 146 97" fill="none" stroke-width="1.8" style="stroke:var(--ink-2)" marker-end="url(#s-ink)"/><rect x="150" y="54" width="48" height="86" rx="6" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.8"/><text x="174" y="92" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">ID/EX</text><text x="174" y="114" text-anchor="middle" font-size="11.5" style="fill:var(--accent)">锁死</text><path d="M 198 97 L 214 97" fill="none" stroke-width="1.8" style="stroke:var(--ink-2)" marker-end="url(#s-ink)"/><rect x="218" y="54" width="64" height="86" rx="6" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.8"/><text x="250" y="92" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">EX/MEM</text><text x="250" y="114" text-anchor="middle" font-size="11.5" style="fill:var(--accent)">锁死</text><path d="M 282 97 L 308 97" fill="none" stroke-width="1.8" style="stroke:var(--ink-2)" marker-end="url(#s-ink)"/><rect x="312" y="46" width="144" height="102" rx="8" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:2"/><text x="384" y="74" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">MEM 阶段 + MMU</text><text x="384" y="99" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">TLB Miss 等查页表</text><text x="384" y="124" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-causes)">拉高 stall = 1</text><path d="M 456 97 L 476 97" fill="none" stroke-width="1.8" style="stroke:var(--ink-2)" marker-end="url(#s-ink)"/><rect x="480" y="46" width="86" height="102" rx="6" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:2"/><text x="523" y="74" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">MEM/WB</text><text x="523" y="99" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--r-contrast)">塞入 NOP</text><text x="523" y="122" text-anchor="middle" font-size="11.5" style="fill:var(--ink-2)">RegWrite = 0</text><path d="M 566 97 L 586 97" fill="none" stroke-width="1.8" style="stroke:var(--ink-2)" marker-end="url(#s-ink)"/><rect x="590" y="46" width="118" height="102" rx="8" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.8"/><text x="649" y="74" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ok)">WB 阶段</text><text x="649" y="99" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">更老的指令</text><text x="649" y="122" text-anchor="middle" font-size="12.5" style="fill:var(--ok)">正常写回退休</text><path d="M 384 148 L 384 198 L 41 198 L 41 144" fill="none" stroke-width="2.2" style="stroke:var(--accent)" marker-end="url(#s-blue)"/><path d="M 106 198 L 106 144" fill="none" stroke-width="2" style="stroke:var(--accent)" marker-end="url(#s-blue)"/><path d="M 174 198 L 174 144" fill="none" stroke-width="2" style="stroke:var(--accent)" marker-end="url(#s-blue)"/><path d="M 250 198 L 250 144" fill="none" stroke-width="2" style="stroke:var(--accent)" marker-end="url(#s-blue)"/><text x="214" y="217" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--accent)">EN = ~stall = 0（关闭写使能，拒绝更新）</text><path d="M 384 198 L 523 198 L 523 152" fill="none" stroke-width="2.2" style="stroke:var(--r-contrast)" marker-end="url(#s-red)"/><text x="523" y="217" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--r-contrast)">下游切口清成 NOP</text><rect x="12" y="236" width="340" height="102" rx="8" style="fill:var(--paper);stroke:var(--accent);stroke-width:1.5"/><text x="26" y="261" font-size="14" font-weight="bold" style="fill:var(--accent)">Stall（暂停冻结）的电路本质</text><text x="26" y="285" font-size="13" style="fill:var(--ink)">把触发器写使能 EN 置 0（旧输出 Q 绕回 D 端）。</text><text x="26" y="306" font-size="13" style="fill:var(--ink)">指令和数据原封不动留着，等 stall 变回 0 后</text><text x="26" y="326" font-size="13" style="fill:var(--ink-2)">立刻无缝继续跑（用于 TLB Miss、Cache Miss、数据冒险）。</text><rect x="368" y="236" width="340" height="102" rx="8" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.5"/><text x="382" y="261" font-size="14" font-weight="bold" style="fill:var(--r-contrast)">Flush（冲刷清零）的电路本质</text><text x="382" y="285" font-size="13" style="fill:var(--ink)">用 MUX 强行把触发器 D 端切到全 0（NOP 气泡）。</text><text x="382" y="306" font-size="13" style="fill:var(--ink)">彻底作废并丢弃年轻指令，永不恢复</text><text x="382" y="326" font-size="13" style="fill:var(--ink-2)">（用于分支预测猜错、或触发 Exception 时）。</text></svg>
<!-- vl-svg-end -->
