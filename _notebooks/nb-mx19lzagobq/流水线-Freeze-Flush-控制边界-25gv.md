---
id: nmx74w4yd25gv
title: 流水线 Freeze/Flush 控制边界
summary: 厘清阶段 X 触发事件时 prev/X 与 X/next 的冻结与清空分工，区分 Stall、分支误预测与异常控制。
tags: [Pipeline, Hazard Control, RTL]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx727ahrqo11
sourceThread: mx57abouuvo6
createdAt: "2026-12-03T05:48:28.309Z"
updatedAt: "2026-12-03T05:48:28.309Z"
---

## 核心定位
解决流水线在阶段 `X` 发生数据冒险、分支误预测或异常时的**寄存器控制边界**问题。核心本质是区分 `prev/X` 及上游（管后续年轻指令）与 `X/next`（管当前指令向下交差），而非死背「冻结找输入、Flush 找输出」。

## 结构骨架
当事件在阶段 `X` 触发时，按「两问法」直接映射 RTL 控制信号：
- **上游边界（`prev/X` 及更上游，含 `PC`）** -> 问：**后面的年轻指令还要不要？**
  - 要保留（等当前指令完成）-> **Freeze（冻结）**，保持寄存器值不变
  - 要作废（误取或异常后）-> **Flush（清空）**，清零控制位注入 `NOP`
- **下游边界（`X/next` 流水线寄存器）** -> 问：**阶段 `X` 这条指令自己能不能往下交差？**
  - 没算完或已出错 -> **Flush（清空 / Inject Bubble）**，防止脏结果进入下一级
  - 本身合法且已完成 -> **Pass（正常放行）**，允许继续流向 `MEM`/`WB`

## 关键权衡（Tradeoffs）
不同流水线事件的左右边界动作对比（触发阶段为 `X`）：

| 触发事件 | `prev/X` 及上游（年轻指令） | `X/next`（当前指令） | 控制口诀与意图 |
| :--- | :--- | :--- | :--- |
| **Stall（暂停）** | **Freeze（冻结）** | **Flush（插 NOP 气泡）** | 左冻右清：保住等待指令，拦住未完成指令 |
| **Branch Misprediction（分支预测错误）** | **Flush（清空）** | **Pass（放行）** | 只清左不清右：杀掉误取指令，放行合法分支 |
| **Exception（异常）** | **Flush（清空）** | **Flush（清空）** | 左右全清：年轻指令与出错指令一并作废 |

## 避坑与边界
- **误区：把 Flush 简单等同于「只清输出寄存器 `X/next`」**
  Flush 清哪边取决于要杀掉哪批指令。Branch Misprediction 恰恰只清 `prev/X` 及上游，**绝不能清 `X/next`**。
- **边界案例：带写回副作用的跳转指令（如 `jalr`）**
  若分支预测错误时误清了 `X/next`，`jalr` 本身会被吞掉，导致后续 `WB` 阶段无法正确写回返回地址 `ra`。
- **精确异常（Precise Exception）边界**
  Exception 必须同时清空 `X/next`，确保阶段 `X` 中出错的指令本身不留下任何架构副作用（architectural side effects）。

## 10 秒自测
1. 在 `EX` 阶段检测到 `jalr` 分支预测错误时，对 `ID/EX` 及上游和 `EX/MEM` 分别做什么？为什么？
<details><summary>点击核对要点</summary>
清空 `IF/ID`、`ID/EX`（杀掉误取的年轻指令），但**放行 `EX/MEM`**；因为 `jalr` 本身是合法指令，还需流到 `WB` 写回 `ra`。
</details>

2. Stall 和 Exception 都会清空 `X/next`，两者对 `prev/X` 及上游的处理有何本质区别？
<details><summary>点击核对要点</summary>
Stall 对 `prev/X` 及上游做 **Freeze**（年轻指令只是暂等，之后还要执行）；Exception 对 `prev/X` 及上游做 **Flush**（年轻指令必须作废以保证精确异常）。
</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 426" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,1 L9,5 L0,9 Z" style="fill:var(--ink-3)"/></marker></defs><rect x="0" y="0" width="720" height="426" rx="10" style="fill:var(--sheet)"/><text x="360" y="28" text-anchor="middle" font-size="17" font-weight="bold" style="fill:var(--ink)">以出问题的阶段 X 为界：左侧 prev/X 与右侧 X/next 分别怎么处理</text><text x="76" y="56" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink-2)">触发场景</text><text x="256" y="56" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink-2)">左侧：prev/X 及更上游</text><text x="415" y="56" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink-2)">阶段 X</text><text x="549" y="56" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink-2)">右侧：X/next</text><text x="675" y="56" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink-2)">更下游</text><line x1="10" y1="66" x2="710" y2="66" style="stroke:var(--rule);stroke-width:1.5"/><rect x="10" y="78" width="132" height="88" rx="8" style="fill:var(--paper);stroke:var(--rule)"/><text x="76" y="114" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">Stall 暂停</text><text x="76" y="140" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">如 MEM 缓存未命中</text><rect x="158" y="78" width="196" height="88" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:2"/><text x="256" y="114" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--accent)">Freeze 冻结（EN 置 0）</text><text x="256" y="140" text-anchor="middle" font-size="14" style="fill:var(--ink)">锁住 X 的输入与年轻指令</text><line x1="354" y1="122" x2="370" y2="122" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="372" y="78" width="86" height="88" rx="8" style="fill:var(--marker);fill-opacity:0.25;stroke:var(--marker);stroke-width:2"/><text x="415" y="114" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">阶段 X</text><text x="415" y="140" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">原地等待</text><line x1="458" y1="122" x2="474" y2="122" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="476" y="78" width="146" height="88" rx="8" style="fill:var(--r-causes);fill-opacity:0.15;stroke:var(--r-causes);stroke-width:2"/><text x="549" y="114" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--r-causes)">清空塞入 NOP</text><text x="549" y="140" text-anchor="middle" font-size="14" style="fill:var(--ink)">拦住未完成结果</text><line x1="622" y1="122" x2="638" y2="122" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="640" y="78" width="70" height="88" rx="8" style="fill:var(--ok);fill-opacity:0.12;stroke:var(--ok);stroke-width:1.5"/><text x="675" y="114" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ok)">照常</text><text x="675" y="138" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">流动</text><rect x="10" y="182" width="132" height="88" rx="8" style="fill:var(--paper);stroke:var(--rule)"/><text x="76" y="218" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">分支猜错</text><text x="76" y="244" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">如 EX 发现跳错</text><rect x="158" y="182" width="196" height="88" rx="8" style="fill:var(--r-contrast);fill-opacity:0.12;stroke:var(--r-contrast);stroke-width:2"/><text x="256" y="218" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">Flush 清零</text><text x="256" y="244" text-anchor="middle" font-size="14" style="fill:var(--ink)">杀掉误取的年轻指令</text><line x1="354" y1="226" x2="370" y2="226" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="372" y="182" width="86" height="88" rx="8" style="fill:var(--marker);fill-opacity:0.25;stroke:var(--marker);stroke-width:2"/><text x="415" y="218" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">阶段 X</text><text x="415" y="244" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">自身合法</text><line x1="458" y1="226" x2="474" y2="226" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="476" y="182" width="146" height="88" rx="8" style="fill:var(--ok);fill-opacity:0.15;stroke:var(--ok);stroke-width:2"/><text x="549" y="218" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ok)">正常放行</text><text x="549" y="244" text-anchor="middle" font-size="14" style="fill:var(--ink)">不清空，继续往后</text><line x1="622" y1="226" x2="638" y2="226" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="640" y="182" width="70" height="88" rx="8" style="fill:var(--ok);fill-opacity:0.12;stroke:var(--ok);stroke-width:1.5"/><text x="675" y="218" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ok)">照常</text><text x="675" y="242" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">流动</text><rect x="10" y="286" width="132" height="88" rx="8" style="fill:var(--paper);stroke:var(--rule)"/><text x="76" y="322" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">Exception 异常</text><text x="76" y="348" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">如 MEM 触发缺页</text><rect x="158" y="286" width="196" height="88" rx="8" style="fill:var(--r-contrast);fill-opacity:0.12;stroke:var(--r-contrast);stroke-width:2"/><text x="256" y="322" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">Flush 清零</text><text x="256" y="348" text-anchor="middle" font-size="14" style="fill:var(--ink)">杀掉所有年轻指令</text><line x1="354" y1="330" x2="370" y2="330" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="372" y="286" width="86" height="88" rx="8" style="fill:var(--r-contrast);fill-opacity:0.12;stroke:var(--r-contrast);stroke-width:2"/><text x="415" y="322" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">阶段 X</text><text x="415" y="348" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">自身出错</text><line x1="458" y1="330" x2="474" y2="330" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="476" y="286" width="146" height="88" rx="8" style="fill:var(--r-contrast);fill-opacity:0.12;stroke:var(--r-contrast);stroke-width:2"/><text x="549" y="322" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">Flush 清零</text><text x="549" y="348" text-anchor="middle" font-size="14" style="fill:var(--ink)">杀掉当前出错指令</text><line x1="622" y1="330" x2="638" y2="330" marker-end="url(#arr)" style="stroke:var(--ink-3);stroke-width:2"/><rect x="640" y="286" width="70" height="88" rx="8" style="fill:var(--ok);fill-opacity:0.12;stroke:var(--ok);stroke-width:1.5"/><text x="675" y="322" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ok)">照常</text><text x="675" y="346" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">流动</text><text x="360" y="406" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">口诀：左侧 prev/X 决定年轻指令是等还是死；右侧 X/next 只看阶段 X 自己能不能继续往下走。</text></svg>
<!-- vl-svg-end -->
