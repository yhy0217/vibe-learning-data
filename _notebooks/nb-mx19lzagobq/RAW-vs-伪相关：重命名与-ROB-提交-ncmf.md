---
id: nmxhgsnhbncmf
title: RAW vs 伪相关：重命名与 ROB 提交
summary: 区分 RAW 真相关与伪相关，拆解 OoO 核靠重命名消 WAW/WAR、靠 ROB 顺序提交保精确异常与 PRF 回收。
tags: [Pipeline, Out-of-Order, Register Renaming, ROB]
sourceTopic: mxgtzruhcj4
sourceTitle: "Unit 5: pipeline"
sourceQa: mxhfxd93mg7w
sourceThread: mxh3q4vo57sx
createdAt: "2026-12-10T11:19:22.847Z"
updatedAt: "2026-12-10T11:19:22.847Z"
---

## 核心定位

现代乱序核采用 **Out-of-Order Execution / Completion, In-Order Commit（乱序执行/写回，顺序提交）** 范式：用 **Register Renaming（寄存器重命名）** 彻底消灭 WAW/WAR 伪相关以释放并行度，用 **ROB（Reorder Buffer，重排序缓冲区）** 兜底精确异常、推测回滚与有限物理寄存器的安全回收。

## 结构骨架

- **数据相关本质分化**
  - **RAW（Read-after-Write，真数据相关 / True Data Dependence）**：依赖前序指令产出的**物理数值（Value）**，属算法因果律；即使寄存器无限（如编译器 **SSA，静态单赋值**）也无法靠改名消除，只能靠 **Forwarding（前递）** 缩短等待、乱序调度找无关指令插空，或前沿的 **Value Prediction（值预测）** 投机绕过。
  - **WAW / WAR（Name Dependence，伪相关）**：仅因复用同一**存储容器名字**产生冲突，换物理槽位即解。
- **OoO 核两阶段分工**
  - **Rename -> Execute & Writeback（放开乱序写回，100% 掐断重名）**：前端查 **RAT（Register Alias Table，重命名映射表）**，从 **Free List（空闲物理寄存器池）** 给每条写指令分配唯一 **Physical Register（物理寄存器，如 `P10`、`P12`）**，各指令乱序写回 **PRF（Physical Register File，物理寄存器堆）** 互不撞车。
  - **In-Order Commit（顺序提交闸门）**：ROB 按程序顺序退休指令，承担两项职责：
    1. **Precise Exceptions（精确异常）与 Speculation Rollback（分支预测失败回滚）**：防止未确认的年轻指令污染架构状态。
    2. **Physical Register Reclamation（物理寄存器回收）**：按序确认旧值不再有读者后，将物理寄存器退回 Free List 循环复用。
- **PRF 规模与回收黄金法则**
  - **回收时机**：老指令 `I1` 写 `x3 -> P10`，年轻指令 `I3` 重写 `x3 -> P12`；**必须等到 `I3` 顺序 Commit 时** 才能回收 `P10`（此时比 `I3` 老的指令已全部退休，比 `I3` 年轻的指令均指向 `P12`，`P10` 读者数严格归零）。
  - **等效无限寄存器条件**：设架构寄存器数为 $N_{\text{arch}}$、在飞指令窗口大小为 $W$，满足 $N_{\text{PRF}} \ge N_{\text{arch}} + W$ 时 Free List 永不耗尽。

## 关键权衡（Tradeoffs）

| 维度 / 机制 | 解决的核心问题 | 代价与限制 |
| --- | --- | --- |
| **Register Renaming + PRF** | 消灭在飞窗口内 WAW / WAR，允许乱序写回 | 增加 RAT、Free List 与大 PRF 的面积和功耗 |
| **ROB（In-Order Commit）** | 精确异常、分支回滚、PRF 安全回收 | 增加提交带宽与 ROB 队列硬件开销 |
| **$N_{\text{PRF}} < N_{\text{arch}} + W$** | 节省芯片面积与功耗 | Free List 耗尽时触发 **Rename Stall**，损失吞吐 |
| **Value Prediction（值预测）** | 尝试投机打破 RAW 关键路径 | 猜错回滚代价与能耗极高，商用 CPU 极少全面启用 |

## 避坑与边界

- **误区 1：以为 OoO 核靠 In-Order Commit 来防 WAW/WAR**。实际上执行与写回阶段完全允许乱序，WAW/WAR 已在 Rename 阶段 100% 掐断；顺序提交是为了精确异常、回滚与安全回收物理寄存器。
- **误区 2：以为 Free List 耗尽会导致 WAW/WAR 漏进来**。物理寄存器用完时，前端仅会触发 **Rename Stall（Structural Hazard，结构冒险）** 暂停发射，绝不会破坏在飞指令的唯一重名保证。
- **误区 3：以为 `I1` 提交后就能立刻回收它写的 `P10`**。夹在 `I1` 与下一次写同架构寄存器的 `I3` 之间的指令（甚至未来指令）仍可能读 `P10`，必须等到 `I3` 顺序 Commit 才安全。

## 10 秒自测

1. 为什么芯片上 PRF 数量有限（如 128–512 个），却依然能保证乱序执行时 100% 不发生 WAW/WAR？
<details><summary>点击核对要点</summary>硬件只需保证「同时在飞的指令窗口内不重名」；当 Free List 被抢空时，Rename 阶段直接触发 Rename Stall（Structural Hazard）暂停放行新指令，等 ROB 队头顺序提交并回收空闲寄存器后再继续。</details>

2. `I1` 写 `x3`（分配 `P10`），`I2` 读 `x3`，`I3` 重写 `x3`（分配 `P12`）。`P10` 最早何时可以归还 Free List？为什么？
<details><summary>点击核对要点</summary>最早在 `I3` 按程序顺序 Commit 时。因为 ROB 顺序提交保证了所有比 `I3` 老的指令（含 `I1`、`I2`）已执行完并退休，且所有比 `I3` 年轻的指令在 Rename 时已映射到 `P12`，此时 `P10` 读者数 100% 归零。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 860 452" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr-ink" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1.5 L 9 5 L 0 8.5 z" style="fill:var(--ink)"/></marker><marker id="arr-acc" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1.5 L 9 5 L 0 8.5 z" style="fill:var(--accent)"/></marker><marker id="arr-ok" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1.5 L 9 5 L 0 8.5 z" style="fill:var(--ok)"/></marker><marker id="arr-warn" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1.5 L 9 5 L 0 8.5 z" style="fill:var(--r-causes)"/></marker></defs><rect x="12" y="40" width="232" height="310" rx="8" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.4"/><text x="24" y="60" font-size="14" font-weight="bold" style="fill:var(--ink)">1. Rename 阶段（掐断条件 A）</text><rect x="22" y="72" width="212" height="120" rx="6" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><polygon points="22,174 32,180 22,186" style="fill:none;stroke:var(--ink);stroke-width:1.4"/><text x="32" y="93" font-size="14" font-weight="bold" style="fill:var(--ink)">RAT (重命名映射表)</text><text x="32" y="116" font-size="12.5" style="fill:var(--ink)">I1: mul x3 → 分配 P10</text><text x="32" y="136" font-size="12.5" style="fill:var(--ink)">I2: add x4,x3 → 读P10 写P11</text><text x="32" y="156" font-size="12.5" style="fill:var(--ok)">I3: add x3 → 分配 P12 (拆WAW)</text><text x="38" y="181" font-size="11.5" style="fill:var(--ink-2)">窗口内每次写都领新物理号</text><rect x="22" y="230" width="212" height="96" rx="6" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><polygon points="22,308 32,314 22,320" style="fill:none;stroke:var(--ink);stroke-width:1.4"/><text x="32" y="251" font-size="14" font-weight="bold" style="fill:var(--ink)">Free List (空闲物理号池)</text><text x="32" y="273" font-size="12.5" style="fill:var(--ink)">可用队列: P13, P14, P15 ...</text><text x="32" y="295" font-size="12" style="fill:var(--r-causes)">池空时拉高 RenameStall 停前端</text><text x="38" y="315" font-size="11.5" style="fill:var(--ink-2)">属结构冒险，绝不放重名入窗</text><path d="M 128 230 V 195" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr-ink)"/><text x="136" y="217" font-size="12.5" style="fill:var(--ink)">发新号 P_k</text><path d="M 62 326 V 342 H 16" style="fill:none;stroke:var(--r-causes);stroke-width:1.6;stroke-dasharray:5,4" marker-end="url(#arr-warn)"/><text x="68" y="342" font-size="11.5" style="fill:var(--r-causes)">RenameStall (池空停前端)</text><rect x="260" y="40" width="348" height="310" rx="8" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.6;stroke-dasharray:6,4"/><text x="272" y="60" font-size="14" font-weight="bold" style="fill:var(--ok)">2. 乱序执行与乱序写回（条件 B 完全放开）</text><rect x="272" y="76" width="96" height="192" rx="6" style="fill:var(--paper);stroke:var(--ink);stroke-width:1.8"/><polygon points="272,250 282,256 272,262" style="fill:none;stroke:var(--ink);stroke-width:1.4"/><text x="282" y="98" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Issue Queue</text><text x="288" y="115" font-size="12" style="fill:var(--ink-2)">(发射队列)</text><text x="280" y="145" font-size="12.5" style="fill:var(--ok)">I3: 就绪先发</text><text x="280" y="174" font-size="12.5" style="fill:var(--ink)">I1: 就绪发乘</text><text x="280" y="204" font-size="12.5" style="fill:var(--r-causes)">I2: 等 P10</text><text x="280" y="224" font-size="11.5" style="fill:var(--r-causes)">(RAW 消不掉)</text><polygon points="408,86 456,102 456,142 408,158 408,131 422,122 408,113" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><text x="424" y="127" font-size="13" font-weight="bold" style="fill:var(--ink)">ALU</text><text x="398" y="175" font-size="12" style="fill:var(--ok)">1拍: I3先写P12</text><rect x="402" y="192" width="64" height="54" rx="5" style="fill:var(--paper);stroke:var(--ink);stroke-width:1.8"/><text x="417" y="217" font-size="13.5" font-weight="bold" style="fill:var(--ink)">MUL</text><text x="418" y="236" font-size="12" style="fill:var(--ink-2)">4 拍</text><text x="398" y="263" font-size="12" style="fill:var(--ink)">I1 后写 P10</text><rect x="498" y="76" width="98" height="192" rx="6" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><polygon points="498,250 508,256 498,262" style="fill:none;stroke:var(--ink);stroke-width:1.4"/><text x="532" y="98" font-size="14" font-weight="bold" style="fill:var(--ink)">PRF</text><text x="508" y="115" font-size="12" style="fill:var(--ink-2)">物理寄存器堆</text><text x="508" y="146" font-size="12.5" style="fill:var(--ok)">P12 ← I3(早)</text><text x="508" y="176" font-size="12.5" style="fill:var(--ink)">P10 ← I1(晚)</text><text x="508" y="206" font-size="12.5" style="fill:var(--ink-2)">P11 ← I2(等)</text><text x="506" y="238" font-size="11.5" style="fill:var(--ok)">槽位独立不覆盖</text><path d="M 234 132 H 269" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr-ink)"/><path d="M 368 122 H 405" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr-ink)"/><path d="M 368 219 H 399" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr-ink)"/><path d="M 456 122 H 495" style="fill:none;stroke:var(--ok);stroke-width:2" marker-end="url(#arr-ok)"/><path d="M 466 219 H 495" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr-ink)"/><rect x="272" y="280" width="324" height="58" rx="6" style="fill:var(--marker);fill-opacity:0.22;stroke:var(--r-causes);stroke-width:1.5"/><text x="284" y="302" font-size="13" font-weight="bold" style="fill:var(--r-causes)">RAW 真数据相关：即使寄存器无限多也必然存在</text><text x="284" y="324" font-size="12.5" style="fill:var(--ink)">I2 要的是 P10 的物理值，必须等 I1 算完唤醒/前递</text><rect x="624" y="40" width="224" height="310" rx="8" style="fill:var(--accent-soft);fill-opacity:0.4;stroke:var(--accent);stroke-width:1.6"/><text x="636" y="60" font-size="14" font-weight="bold" style="fill:var(--accent)">3. 顺序提交（并非防 WAW/WAR）</text><rect x="636" y="76" width="200" height="134" rx="6" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><polygon points="636,192 646,198 636,204" style="fill:none;stroke:var(--ink);stroke-width:1.4"/><text x="648" y="98" font-size="14" font-weight="bold" style="fill:var(--ink)">ROB (重排序缓冲区)</text><text x="648" y="122" font-size="12.5" style="fill:var(--ink)">队头 I1 (覆盖旧 x3 = P3)</text><text x="648" y="144" font-size="12.5" style="fill:var(--ink)">队中 I2 (覆盖旧 x4 = P4)</text><text x="648" y="166" font-size="12.5" style="fill:var(--ink)">队尾 I3 (覆盖旧 x3 = P10)</text><text x="652" y="197" font-size="11.5" style="fill:var(--ink-2)">严格按程序顺序出队退休</text><rect x="636" y="224" width="200" height="114" rx="6" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.4"/><text x="648" y="246" font-size="13.5" font-weight="bold" style="fill:var(--accent)">ROB 顺序提交的真正使命：</text><text x="648" y="269" font-size="12.5" style="fill:var(--ink)">① 精确异常与分支预测回滚</text><text x="648" y="291" font-size="12.5" style="fill:var(--ink)">② 确信旧物理号无人再读，</text><text x="648" y="311" font-size="12.5" style="fill:var(--ok)">   安全回收 P_old 循环复用</text><path d="M 596 156 H 633" style="fill:none;stroke:var(--accent);stroke-width:1.8;stroke-dasharray:5,4" marker-end="url(#arr-acc)"/><text x="598" y="147" font-size="11.5" style="fill:var(--accent)">Done</text><path d="M 736 350 V 392 H 128 V 330" style="fill:none;stroke:var(--ok);stroke-width:2.4" marker-end="url(#arr-ok)"/><text x="432" y="382" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ok)">I3 顺序提交后，硬件确信无人再读 P10 → 将 P10 归还 Free List（有限 PRF 模拟出「窗口内无限名字」）</text><line x1="24" y1="430" x2="56" y2="430" style="stroke:var(--ink);stroke-width:2"/><text x="64" y="435" font-size="12.5" style="fill:var(--ink-2)">实线 = Datapath / 数据与物理号流</text><line x1="288" y1="430" x2="320" y2="430" style="stroke:var(--accent);stroke-width:1.8;stroke-dasharray:5,4"/><text x="328" y="435" font-size="12.5" style="fill:var(--ink-2)">虚线 = Control / 完成与停顿信号</text><polygon points="552,424 562,430 552,436" style="fill:none;stroke:var(--ink);stroke-width:1.4"/><text x="570" y="435" font-size="12.5" style="fill:var(--ink-2)">▷ = CLK 时钟边界（寄存器）</text></svg>
<!-- vl-svg-end -->
