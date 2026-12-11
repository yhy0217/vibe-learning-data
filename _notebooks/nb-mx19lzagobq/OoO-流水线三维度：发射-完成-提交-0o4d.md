---
id: nmxjlb5wl0o4d
title: OoO 流水线三维度：发射/完成/提交
summary: 拆解 Issue/Complete/Commit 三维，穷举 5 种流水线形态，看清乱序执行与按序提交的权衡。
tags: [ECE 320, Superscalar, Out-of-Order, ROB]
sourceTopic: mxhl1513ver
sourceTitle: "Unit 10: Superscalar"
sourceQa: mxjjfovg47yk
sourceThread: mxji9bdfpkej
createdAt: "2026-12-11T23:01:17.349Z"
updatedAt: "2026-12-11T23:01:17.349Z"
---

## 核心定位

单靠「乱序执行（Out-of-Order Execution）」一个词无法说清流水线的真实行为。把指令生命周期拆成 **Issue（发射）× Complete（执行完成）× Commit（正式提交）** 三个维度，才能看懂 CPU 如何兼顾**高吞吐（后端乱序跑满硬件）**与**程序正确性（对外按序生效与精确异常）**。

## 结构骨架

### 1. 三个关键阶段
- **Dispatch（派发，按序）→ Issue（发射，可乱序）**：前端先把指令按序放进等待队列（Dispatch）；操作数就绪后，调度器挑出指令送进执行单元开始算（Issue）。
- **Execute & Complete（执行与完成）**：指令在执行单元算完，把结果写回内部缓冲或转发网络。乱序完成有两个来源：
  - 前端本来就 **Out-of-Order Issue（乱序发射）**；
  - 前端虽 **In-Order Issue（按序发射）**，但各功能单元延迟不同（如 1 拍整数 ALU vs 3 拍浮点乘 `E*`），短指令在后端「超车」先算完。
- **Commit / Retire（正式提交 / 退休）**：结果真正永久写入架构寄存器或内存，并按程序顺序响应异常（**Precise Exceptions，精确异常**）。现代 CPU 靠 **Reorder Buffer（ROB，重排序缓冲）** 把「算完」和「生效」彻底隔开。

### 2. 集合减法模型
- 全部理论组合为 $2^3 = 8$ 种，扣除 **2 条硬件因果铁律**（剔除 3 种非法组合），真实世界只剩 **5 种**合法流水线：
  1. **OoO Issue → 必有 OoO Complete**：发出去就已经乱序，流水线机制上不可能保证按序算完。
  2. **OoO Commit → 必有 OoO Complete**：还没算完就不可能提前提交。

## 关键权衡（Tradeoffs）

| 编号 | Issue / Complete / Commit | 代表机器 / 课件对应 | WAW / WAR 冒险 | 精确异常（Precise Exceptions） |
| :--- | :--- | :--- | :--- | :--- |
| ① | **In / In / In** | 经典 5 级标量/超标量（Slide 6–7） | 无（同节奏走完） | 有 |
| ② | **In / OoO / In** | 按序发射 + 变延迟功能单元 + ROB | 靠 ROB / 重命名隔离 | 有 |
| ③ | **In / OoO / OoO** | 早期变延迟浮点流水线（如 Slide 10 直接写回 `F-regfile` 无 ROB） | **有 WAW**（短指令超车覆盖）；发射时读操作数则通常无 WAR | **无**（长指令报错时，短指令已改坏架构状态） |
| ④ ★ | **OoO / OoO / In** | **现代乱序超标量**（Slide 24：Pentium Pro、Core i7、Apple M 系列） | 理论上都有，靠 **Register Renaming（寄存器重命名）** 彻底消除 | **有**（靠 **ROB** 按原序提交与回滚） |
| ⑤ | **OoO / OoO / OoO** | 经典 **Scoreboard（CDC 6600）**、初代 **Tomasulo（IBM 360/91）**（无 ROB） | 需专门硬件停顿或重命名 | **无** |

> 结论：**④ OoO / OoO / In** 是现代高性能 CPU 的标准答案——用前端乱序发射榨干执行单元，用 Register Renaming 扫清伪数据依赖，再用 ROB 在最后兜底恢复程序顺序。

## 避坑与边界

- **别把 Complete（完成）和 Commit（提交）混为一谈**：Complete 只是「算完了」，Commit 才是「盖章生效」。如果两者合一（无 ROB），一旦后端乱序算完就直接改写架构状态，就会丢掉精确异常。
- **即使所有指令延迟完全相同，OoO Issue 也必然导致 OoO Complete**：延迟相同时，晚发的指令一定晚完，结果仍是乱序；只有极少数「先发长指令 + 后发短指令」的巧合才可能对齐，不能当作流水线保证。
- **区分 Dispatch 和 Issue**：在现代乱序微架构（及下一单元 Dynamic Scheduling）中，前端按序进等待队列叫 **Dispatch**，队列里就绪后挑进执行单元才叫 **Issue**，读教材和论文时别看串。

## 10 秒自测

1. **为什么现代 CPU 费劲加一个 ROB，把 Complete 和 Commit 拆成两步？**
<details><summary>点击核对要点</summary>后端需要乱序算完（OoO Complete）来掩盖长延迟并提高吞吐，但对外必须按程序顺序更新架构状态并支持异常回滚（In-Order Commit / Precise Exceptions）。ROB 充当临时缓冲区，让指令先乱序算完暂存，再按原序「盖章生效」。</details>

2. **In-Order Issue（按序发射）的流水线，为什么仍可能出现 WAW 冒险和无法实现精确异常？**
<details><summary>点击核对要点</summary>因为不同功能单元延迟不同（如 1 拍 ALU 和 3 拍乘法器），后发射的短指令会超车先算完（OoO Complete）。如果没有 ROB，短指令直接写回架构寄存器（OoO Commit）就会覆盖长指令的结果（WAW），且若长指令随后触发异常，架构状态已被破坏。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 392"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink)"/></marker><marker id="arr-red" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--r-contrast)"/></marker></defs><text x="105" y="24" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">1. Issue（发射）</text><text x="105" y="42" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">送进执行单元开始算</text><text x="335" y="24" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">2. Complete（执行完成）</text><text x="335" y="42" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">算出结果，可转发给后续指令</text><text x="598" y="24" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">3. Commit（正式提交）</text><text x="598" y="42" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">永久写入架构状态并处理异常</text><line x1="105" y1="50" x2="105" y2="344" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,4"/><line x1="335" y1="50" x2="335" y2="344" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,4"/><line x1="598" y1="50" x2="598" y2="344" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,4"/><rect x="20" y="100" width="170" height="46" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><text x="105" y="120" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">In-Order Issue</text><text x="105" y="138" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">按程序顺序发射</text><rect x="20" y="256" width="170" height="46" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><text x="105" y="276" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">OoO Issue</text><text x="105" y="294" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">硬件重排，乱序发射</text><rect x="240" y="68" width="190" height="44" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="335" y="87" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">In-Order Complete</text><text x="335" y="104" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">阶段延迟一致，按序算完</text><rect x="240" y="148" width="190" height="44" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="335" y="167" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">OoO Complete</text><text x="335" y="184" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">单元快慢不同，短指令超车</text><rect x="240" y="214" width="190" height="42" rx="8" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.4;stroke-dasharray:5,4"/><text x="335" y="232" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">In-Order Complete ✕</text><text x="335" y="249" text-anchor="middle" font-size="11.8" style="fill:var(--r-contrast)">约束1：发乱了不会自动按序完</text><rect x="240" y="274" width="190" height="44" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="335" y="293" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">OoO Complete</text><text x="335" y="310" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">发射已乱，算完必然乱序</text><rect x="490" y="56" width="216" height="38" rx="7" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="598" y="73" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">① In / In / In</text><text x="598" y="88" text-anchor="middle" font-size="11.8" style="fill:var(--ink-2)">经典 5 级流水线（Slide 6）</text><rect x="490" y="100" width="216" height="38" rx="7" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.3;stroke-dasharray:5,4"/><text x="598" y="117" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">In / In / OoO ✕</text><text x="598" y="132" text-anchor="middle" font-size="11.5" style="fill:var(--r-contrast)">约束2：按序算完不会故意乱提交</text><rect x="490" y="146" width="216" height="38" rx="7" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="598" y="163" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">② In / OoO / In</text><text x="598" y="178" text-anchor="middle" font-size="11.8" style="fill:var(--ink-2)">变延迟单元 + ROB 按序提交</text><rect x="490" y="190" width="216" height="38" rx="7" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="598" y="207" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">③ In / OoO / OoO</text><text x="598" y="222" text-anchor="middle" font-size="11.8" style="fill:var(--ink-2)">变延迟无 ROB（会引入 WAW）</text><rect x="490" y="250" width="216" height="42" rx="7" style="fill:var(--marker);stroke:var(--ink);stroke-width:2"/><text x="598" y="268" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">④ OoO / OoO / In ★</text><text x="598" y="284" text-anchor="middle" font-size="12" style="fill:var(--ink)">现代 CPU 主力（Core i7 等）</text><rect x="490" y="298" width="216" height="38" rx="7" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="598" y="315" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">⑤ OoO / OoO / OoO</text><text x="598" y="330" text-anchor="middle" font-size="11.8" style="fill:var(--ink-2)">早期无 ROB 乱序机（Tomasulo）</text><path d="M 190 116 L 214 116 L 214 90 L 238 90" style="fill:none;stroke:var(--ink);stroke-width:1.6" marker-end="url(#arr)"/><path d="M 190 130 L 214 130 L 214 170 L 238 170" style="fill:none;stroke:var(--ink);stroke-width:1.6" marker-end="url(#arr)"/><path d="M 190 270 L 214 270 L 214 235 L 238 235" style="fill:none;stroke:var(--r-contrast);stroke-width:1.4;stroke-dasharray:5,4" marker-end="url(#arr-red)"/><path d="M 190 286 L 214 286 L 214 296 L 238 296" style="fill:none;stroke:var(--ink);stroke-width:1.6" marker-end="url(#arr)"/><path d="M 430 84 L 460 84 L 460 75 L 488 75" style="fill:none;stroke:var(--ink);stroke-width:1.6" marker-end="url(#arr)"/><path d="M 430 96 L 460 96 L 460 119 L 488 119" style="fill:none;stroke:var(--r-contrast);stroke-width:1.4;stroke-dasharray:5,4" marker-end="url(#arr-red)"/><path d="M 430 164 L 460 164 L 460 165 L 488 165" style="fill:none;stroke:var(--ink);stroke-width:1.6" marker-end="url(#arr)"/><path d="M 430 176 L 460 176 L 460 209 L 488 209" style="fill:none;stroke:var(--ink);stroke-width:1.6" marker-end="url(#arr)"/><path d="M 430 288 L 460 288 L 460 271 L 488 271" style="fill:none;stroke:var(--ink);stroke-width:2" marker-end="url(#arr)"/><path d="M 430 302 L 460 302 L 460 317 L 488 317" style="fill:none;stroke:var(--ink);stroke-width:1.6" marker-end="url(#arr)"/><rect x="20" y="352" width="686" height="30" rx="6" style="fill:var(--code-bg)"/><text x="363" y="371" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">结论：8 种组合减去「OoO Issue 必 OoO Complete」和「OoO Commit 必 OoO Complete」，正好剩 5 种真实形态（黄色为现代主流）</text></svg>
<!-- vl-svg-end -->
