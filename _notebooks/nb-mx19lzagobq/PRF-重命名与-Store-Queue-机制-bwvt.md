---
id: nmxm3f3eubwvt
title: PRF 重命名与 Store Queue 机制
summary: 用「草稿纸」分离乱序执行与顺序提交：PRF 靠 SSA+DAG 消伪依赖，Store Queue 靠反向映射+CAM 管内存转发。
tags: [ECE 320, Dynamic Scheduling, Register Renaming, Store Queue, OoO]
sourceTopic: mxlbkvy2h8q
sourceTitle: "Unit 11: Dynamic Scheduling"
sourceQa: mxm3de1dwpsq
sourceThread: mxld0xygr0ve
createdAt: "2026-12-13T17:03:46.182Z"
updatedAt: "2026-12-13T17:03:46.182Z"
---

## 核心定位

乱序处理器（Out-of-Order Execution）为了既能并行乱序算、又能保证精确异常和程序语义，核心策略是把**「算在草稿纸上」**和**「按程序顺序提交（In-order Commit）」**彻底分开：
- **寄存器侧**：用 **PRF（Physical Register File，物理寄存器堆）** 当草稿纸，配合重命名消除 WAW / WAR 伪依赖。
- **内存侧**：用 **Store Queue（存储队列 / Store Buffer）** 当在途内存地址的草稿纸，兜住未提交的写操作并支持 Store-to-Load Forwarding（写到读转发）。

## 结构骨架

### 1. 寄存器重命名引擎（Register Renaming = 发草稿纸）
- **Freelist（空闲草稿池）**：每次指令要写架构寄存器（如 `x5`），就抽一张全新的物理寄存器（如 `P23`）。
- **RAT（Register Alias Table，映射表）**：1 对 1 查表，永远只记录每个架构寄存器此刻的**最新版本**（本质是 **SSA, Static Single Assignment，静态单赋值**），彻底消灭 WAW / WAR。
- **数据流依赖网（DAG, Directed Acyclic Graph）**：重命名后，顺序指令变成一张只剩 **RAW（真依赖）** 箭头的有向无环图——可多输入汇合（如 `add P23, P17, P0`）、可一对多分叉唤醒；无箭头支路全速乱序并行。
- **零拷贝提交（Commit）**：现代 PRF 没有单独的「架构寄存器本体」。提交时只需把正式生效指针从旧纸 `P17` 挪到新纸 `P23`（草稿直接转正），旧纸 `P17` 立刻回收进 Freelist。

### 2. 内存侧草稿引擎（Store Queue = 反向索引 + CAM）
- **为什么不能用 `{addr: [草稿1, 草稿2...]}` 正向字典？**
  1. 硬件不支持变长 1-to-many 数组；若像 N-way Cache 写死槽位，满了也不能淘汰踢走（未提交 Store 既不能丢也不能提前落盘）。
  2. 地址空间太大（$2^{64}$），建不起全地址 RAT。
  3. **Dispatch 进队时地址还没算出来**，根本没有 Key。
- **实际硬件组织**：按程序顺序分配固定队列槽位 `SQ[0..N]`（**Circular FIFO，环形队列**），做成**反向映射** `SQ[i] -> (address, data)`，等地址算出来再回填。
- **Load 查找与转发**：年轻 `Load` 通过 **CAM（Content-Addressable Memory，内容寻址存储器）** 广播物理地址，一拍匹配所有同地址草稿 -> 屏蔽掉比自己年轻的槽位 -> 用 **Priority Encoder（优先编码器）** 选出离自己最近（最年轻但仍老于 Load）的那一格转发数据。

## 关键权衡（Tradeoffs）

| 维度 | 寄存器侧（PRF + RAT） | 内存侧（Store Queue + CAM） |
| :--- | :--- | :--- |
| **命名空间** | 极小（如 32 个架构寄存器） | 极大（$2^{64}$ 字节地址） |
| **查找方式** | 1 对 1 直接索引（RAT 查表，快且省电） | 反向存储 + CAM 广播匹配（功耗与面积受限于队列深度） |
| **依赖确定时机** | Decode / Rename 阶段即可确定 | Execute 算出有效地址后才能确定 |
| **老化/判新旧** | 靠版本映射天然隔离，无需比年龄 | Circular FIFO 物理位置即年龄，靠优先编码器选最近 |

## 避坑与边界

1. **现代 PRF 提交时不「抄写回本体」**：把草稿抄回架构寄存器是早期 **Data-in-ROB（如 Intel P6）** 的做法；现代 PRF 直接移动指针让草稿转正，零数据搬运。
2. **跨草稿依赖是 DAG，不是单线 Stack**：同一架构寄存器的多次写入是 **SSA 版本迭代**，而不同草稿间的 RAW 依赖会汇合、会分叉，是一张 **DAG（有向无环图）**，不能简化成单线栈。
3. **Store Queue 不用 Age Matrix（年龄矩阵）**：因为 SQ 是严格按程序顺序进出的 **Circular FIFO**，槽位位置本身就是年龄序，用「屏蔽 + Priority Encoder」即可；昂贵的 $N \times N$ **Age Matrix** 真正用在 **Issue Queue（IQ，发射队列）** 里——因为 IQ 乱序出队、新指令见缝插针，物理位置和年龄无关，才需要矩阵来选 Oldest-First 防饥饿。

## 10 秒自测

1. **为什么 Store Queue 不能像 N-way Set-Associative Cache 那样，按地址哈希分桶并写死每组槽位？**
<details><summary>点击核对要点</summary>Cache 槽位满了可以把旧行淘汰/写回内存；但 Store Queue 里存的是未提交的推测性写操作，既不能丢弃也不能提前落盘（否则破坏精确异常和内存序）。另外 Store 进队时地址还没算出来，根本没法哈希分桶。</details>

2. **为什么 Issue Queue 需要 $N \times N$ Age Matrix 来判断老幼，而 Store Queue 不需要？**
<details><summary>点击核对要点</summary>Issue Queue 里的指令乱序发射离开、空位被随机填补，物理槽位顺序早已不代表程序顺序；Store Queue 是严格按程序顺序进出的 Circular FIFO，Head 最老、Tail 最新，位置本身就编码了年龄，只需屏蔽年轻项加 Priority Encoder 即可。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 345"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink-2)"/></marker></defs><rect x="14" y="14" width="336" height="318" rx="10" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.4"/><text x="28" y="39" font-size="14.5" font-weight="bold" style="fill:var(--ink)">寄存器草稿纸：RAT 正向映射与 DAG</text><rect x="28" y="52" width="308" height="84" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.4"/><text x="40" y="75" font-size="13.5" font-weight="bold" style="fill:var(--ink)">RAT 映射表（永远只指向最新 Version）</text><text x="40" y="99" font-size="13" style="fill:var(--ink-2)">x5 对应 P23（旧版 P17 等 Commit 后回收）</text><text x="40" y="121" font-size="13" style="fill:var(--ink-2)">架构寄存器仅 32 个，直接按编号一步查表</text><rect x="28" y="150" width="308" height="168" rx="8" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.3"/><text x="40" y="173" font-size="13.5" font-weight="bold" style="fill:var(--ink)">重命名后变成 DAG（有向无环数据流图）</text><rect x="42" y="188" width="76" height="34" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.3"/><text x="80" y="210" text-anchor="middle" font-size="13" style="fill:var(--ink)">P17(x5旧)</text><rect x="42" y="236" width="76" height="34" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.3"/><text x="80" y="258" text-anchor="middle" font-size="13" style="fill:var(--ink)">P0(x0)</text><line x1="118" y1="205" x2="144" y2="222" style="stroke:var(--ink-2);stroke-width:1.5" marker-end="url(#arr)"/><line x1="118" y1="253" x2="144" y2="236" style="stroke:var(--ink-2);stroke-width:1.5" marker-end="url(#arr)"/><rect x="146" y="211" width="78" height="36" rx="6" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.6"/><text x="185" y="234" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">P23(x5新)</text><line x1="224" y1="222" x2="252" y2="206" style="stroke:var(--ink-2);stroke-width:1.5" marker-end="url(#arr)"/><line x1="224" y1="236" x2="252" y2="252" style="stroke:var(--ink-2);stroke-width:1.5" marker-end="url(#arr)"/><rect x="254" y="188" width="68" height="34" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.3"/><text x="288" y="210" text-anchor="middle" font-size="13" style="fill:var(--ink)">P30</text><rect x="254" y="236" width="68" height="34" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.3"/><text x="288" y="258" text-anchor="middle" font-size="13" style="fill:var(--ink)">P31</text><text x="40" y="301" font-size="13" style="fill:var(--ink-2)">可汇合也可分叉，无箭头连着的就能乱序并行</text><rect x="366" y="14" width="340" height="318" rx="10" style="fill:var(--paper);stroke:var(--rule);stroke-width:1.4"/><text x="380" y="39" font-size="14.5" font-weight="bold" style="fill:var(--ink)">内存草稿纸：SQ 反向存储与 CAM</text><rect x="380" y="52" width="312" height="36" rx="7" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.4"/><text x="536" y="75" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Load 广播 0x100（比 SQ[3] 老）</text><rect x="380" y="100" width="312" height="38" rx="6" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.3"/><text x="390" y="124" font-size="13" style="fill:var(--ink)">SQ[0] 老：0x100 值 11</text><text x="682" y="124" text-anchor="end" font-size="13" style="fill:var(--ink-2)">命中但偏老</text><rect x="380" y="144" width="312" height="38" rx="6" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.3"/><text x="390" y="168" font-size="13" style="fill:var(--ink-2)">SQ[1]：0x200 值 88</text><text x="682" y="168" text-anchor="end" font-size="13" style="fill:var(--ink-3)">地址不符</text><rect x="380" y="188" width="312" height="38" rx="6" style="fill:var(--marker);stroke:var(--ok);stroke-width:1.6"/><text x="390" y="212" font-size="13" font-weight="bold" style="fill:var(--ink)">SQ[2]：0x100 值 42</text><text x="682" y="212" text-anchor="end" font-size="13" font-weight="bold" style="fill:var(--ok)">最近命中！转发</text><rect x="380" y="232" width="312" height="38" rx="6" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,3"/><text x="390" y="256" font-size="13" style="fill:var(--ink-3)">SQ[3] 新：0x100 值 99</text><text x="682" y="256" text-anchor="end" font-size="13" style="fill:var(--ink-3)">更年轻，屏蔽</text><text x="380" y="295" font-size="13" style="fill:var(--ink-2)">FIFO 天然按老到新排好，无需复杂年龄矩阵</text><text x="380" y="316" font-size="13" style="fill:var(--ink-2)">屏蔽更年轻槽位后，用优先编码器选最近一格</text></svg>
<!-- vl-svg-end -->
