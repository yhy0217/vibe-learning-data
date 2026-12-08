---
id: nmxe0t3xkyai2
title: CAM 查表、组相联与乱序核心队列（LSQ/IQ）
summary: 对比 CAM 与组相联的硬件查表权衡，厘清乱序 CPU 中基于 CAM 的 LSQ 与 Issue Queue 工作机制。
tags: [CAM, Cache, LSQ, Issue Queue, 乱序执行]
sourceTopic: mx0yus8ao10
sourceTitle: "Unit 0-3: Course Overview & RISC-V Overview"
sourceQa: mxe0izmos91m
sourceThread: mxb82y1qqczf
createdAt: "2026-12-08T01:28:31.784Z"
updatedAt: "2026-12-08T01:28:31.784Z"
---

## 核心定位

在芯片内部做「按 Key 找 Value」的硬件查表时，必须在**查找速度、面积与功耗**之间做取舍：**小容量表**用 **CAM（Content-Addressable Memory，内容可寻址存储器）** 1 拍并行全扫；**大容量缓存**用 **Set-Associative（组相联）** 先索引再小范围比对。在 **Out-of-Order（OoO，乱序执行）** CPU 中，**LSQ** 与 **Issue Queue** 正是基于小型 CAM 实现动态依赖追踪与唤醒的核心队列。

## 结构骨架

- **硬件查表的两条路线**
  - **Set-Associative Cache（组相联缓存）**：硬件版 Hash Map。先用地址中的 `Set Index`（极简取模哈希）锁定唯一 1 排（Set），再仅对该排的 4~8 个 Way 并行比对 Tag。
  - **Fully-Associative（全相联 / CAM）**：不算哈希、不挑桶。左半边用 **10T CAM** 存 Tag（每行自带比较器），右半边用 **6T SRAM** 存 Data；查找时将 Key 广播给全表每一行，1 拍并行扫完。
- **LSQ（Load/Store Queue，访存队列）—— 乱序 CPU 专属兜底**
  - **SQ（Store Queue）**：按程序顺序暂存所有在途 `Store`，在分支预测确认并正式 **Commit（退休）** 前绝不改写 L1 Cache。
  - **Store-to-Load Forwarding（写到读前递）**：抢跑的 `Load` 算出地址后，用 CAM 扫描 SQ 中所有更老的 `Store` 地址；若命中同地址，直接从 SQ 取最新值，避免读到 L1 中的过期旧值。
- **Issue Queue（发射队列 / Reservation Station，保留站）—— 与 MSHR 同源**
  - **底层结构**：小型 **DFF 寄存器表 + CAM 比较器**。
  - **表项内容**：每条等待指令占一行，记录所需源操作数的物理寄存器标签（`Src1_Tag` / `Src2_Tag`）及就绪位（`R1` / `R2`）。
  - **广播唤醒（Wakeup）**：当某个物理寄存器（如 `P17`）算完后，将其 Tag 广播到全表 CAM，1 拍同时将所有匹配行的就绪位置 1，唤醒多条等待指令。

## 关键权衡（Tradeoffs）

| 维度 | Fully-Associative（全相联 CAM） | 4~8-Way Set-Associative（组相联 SRAM） |
| :--- | :--- | :--- |
| **查表机制** | Key 广播全表，每行并行比对 | `Set Index` 定位 1 排，仅比对 4~8 路 Tag |
| **硬件开销** | 10T CAM 单元 + 每行独立比较器，面积/功耗随行数剧增 | 主体为高密度 6T SRAM，全表只需 4~8 个比较器 |
| **冲突特性** | 无哈希/组冲突（Conflict Miss 最低） | 存在同 Set 冲突，但 4~8 路已大幅缓解 |
| **典型场景** | 小表（数十行内）：TLB、MSHR、LSQ、Issue Queue | 大表（KB~MB 级）：L1 / L2 / L3 Cache |

## 避坑与边界

- **别把所有 Hash Map 都当成 CAM**：软件 Hash Map「先算 `h(Key)` 找桶、再查桶内」对应的是 **Set-Associative Cache**；CAM 完全不挑桶，靠全表暴力广播与比较器并行换取 1 拍零冲突查找。
- **组相联同样能查表，只是分两步省功耗**：大缓存不用全相联不是因为 CAM 不好用，而是成千上万行同时广播比对会导致面积和动态功耗爆炸；组相联用 `Set Index` 缩小候选集，实现了大容量与查表能力的平衡。
- **为什么顺序核（In-Order）不需要 LSQ**：顺序流水线里更老的 `Store` 天然先完成，`Load` 不会提前抢跑，也不存在推测执行的 `Store` 提前污染 L1 的风险；LSQ 是为乱序 `Load` 抢跑和推测执行回滚专门设计的。

## 10 秒自测

1. **为什么 L1/L2 Cache 通常做成 4~8 路组相联，而 LSQ、Issue Queue 和 MSHR 却敢直接用 CAM？**
<details><summary>点击核对要点</summary>
L1/L2 容量大、行数极多，全表放 10T CAM 并行广播的面积和功耗无法承受，必须用 <code>Set Index</code> 缩小范围到 4~8 路再比对；而 LSQ、IQ、MSHR 只需追踪少量在途指令/请求（表项很少），用 CAM 的硬件代价可控，且能换来 1 拍全表广播唤醒或前递。
</details>

2. **乱序执行中，一条抢跑的 `Load` 算出地址后，如何在不读错旧值的前提下拿到最新数据？**
<details><summary>点击核对要点</summary>
用 <code>Load</code> 地址通过 CAM 并行扫描 <b>Store Queue（SQ）</b>中所有更老的未退休 <code>Store</code>；若命中同地址，直接触发 <b>Store-to-Load Forwarding</b>，从 SQ 取最新数据，而不依赖尚未更新的 L1 Cache。
</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 860 316" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink)"/></marker><marker id="arr-ok" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ok)"/></marker></defs><g font-family="system-ui, -apple-system, sans-serif"><rect x="126" y="12" width="308" height="32" rx="6" style="fill:var(--marker);fill-opacity:0.35;stroke:var(--r-causes);stroke-width:1.6"/><text x="280" y="33" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-causes)">ALU 算完并广播 Tag：Result_Tag = P17</text><path d="M 176 44 V 74" style="fill:none;stroke:var(--r-causes);stroke-width:2" marker-end="url(#arr)"/><path d="M 366 44 V 74" style="fill:none;stroke:var(--r-causes);stroke-width:2" marker-end="url(#arr)"/><rect x="22" y="76" width="518" height="166" rx="6" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><rect x="22" y="76" width="518" height="28" rx="6" style="fill:var(--code-bg);stroke:none"/><text x="46" y="95" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ink)">Op</text><text x="176" y="95" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-causes)">Src1_Tag (CAM)</text><text x="266" y="95" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ink)">R1</text><text x="366" y="95" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-causes)">Src2_Tag (CAM)</text><text x="456" y="95" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ink)">R2</text><text x="514" y="95" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ink)">Dst</text><line x1="74" y1="76" x2="74" y2="242" style="stroke:var(--rule);stroke-width:1"/><line x1="242" y1="76" x2="242" y2="242" style="stroke:var(--rule);stroke-width:1"/><line x1="292" y1="76" x2="292" y2="242" style="stroke:var(--rule);stroke-width:1"/><line x1="432" y1="76" x2="432" y2="242" style="stroke:var(--rule);stroke-width:1"/><line x1="484" y1="76" x2="484" y2="242" style="stroke:var(--rule);stroke-width:1"/><line x1="22" y1="104" x2="540" y2="104" style="stroke:var(--rule);stroke-width:1"/><rect x="23" y="105" width="516" height="44" style="fill:var(--ok);fill-opacity:0.12"/><text x="48" y="132" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">ADD</text><text x="158" y="132" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">P17 (==命中!)</text><text x="267" y="132" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">0→1</text><text x="362" y="132" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">P04</text><text x="458" y="132" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">1</text><text x="512" y="132" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">P22</text><line x1="22" y1="150" x2="540" y2="150" style="stroke:var(--rule);stroke-width:1"/><rect x="23" y="151" width="516" height="44" style="fill:var(--ok);fill-opacity:0.12"/><text x="48" y="178" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">SUB</text><text x="158" y="178" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">P09</text><text x="267" y="178" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">1</text><text x="362" y="178" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">P17 (==命中!)</text><text x="458" y="178" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">0→1</text><text x="512" y="178" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">P25</text><line x1="22" y1="196" x2="540" y2="196" style="stroke:var(--rule);stroke-width:1"/><text x="48" y="224" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">MUL</text><text x="158" y="224" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--r-causes)">P17 (==命中!)</text><text x="267" y="224" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-causes)">0→1</text><text x="362" y="224" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">P31 (未好)</text><text x="458" y="224" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--r-contrast)">0</text><text x="512" y="224" text-anchor="middle" font-size="12.5" style="fill:var(--ink)">P28</text><path d="M 540 120 H 568 M 540 134 H 568" style="fill:none;stroke:var(--ok);stroke-width:1.6"/><g transform="translate(568,113)"><path d="M 0,0 L 16,0 A 14,14 0 0,1 16,28 L 0,28 Z" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.8"/><text x="14" y="18" text-anchor="middle" font-size="9.5" font-weight="bold" style="fill:var(--ok)">AND</text></g><path d="M 598 127 H 674" style="fill:none;stroke:var(--ok);stroke-width:2.2" marker-end="url(#arr-ok)"/><text x="636" y="120" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--ok)">Req[0]=1</text><path d="M 540 166 H 568 M 540 180 H 568" style="fill:none;stroke:var(--ok);stroke-width:1.6"/><g transform="translate(568,159)"><path d="M 0,0 L 16,0 A 14,14 0 0,1 16,28 L 0,28 Z" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.8"/><text x="14" y="18" text-anchor="middle" font-size="9.5" font-weight="bold" style="fill:var(--ok)">AND</text></g><path d="M 598 173 H 674" style="fill:none;stroke:var(--ok);stroke-width:2.2" marker-end="url(#arr-ok)"/><text x="636" y="166" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--ok)">Req[1]=1</text><path d="M 540 212 H 568 M 540 226 H 568" style="fill:none;stroke:var(--ink-3);stroke-width:1.4"/><g transform="translate(568,205)"><path d="M 0,0 L 16,0 A 14,14 0 0,1 16,28 L 0,28 Z" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.6"/><text x="14" y="18" text-anchor="middle" font-size="9.5" font-weight="bold" style="fill:var(--ink-3)">AND</text></g><path d="M 598 219 H 674" style="fill:none;stroke:var(--ink-3);stroke-width:1.5" marker-end="url(#arr)"/><text x="636" y="212" text-anchor="middle" font-size="11.5" style="fill:var(--ink-3)">Req[2]=0</text><rect x="678" y="96" width="160" height="140" rx="6" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><text x="758" y="128" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Select 仲裁器</text><text x="758" y="152" text-anchor="middle" font-size="12" style="fill:var(--ok);font-weight:bold">挑出 ADD 与 SUB</text><text x="758" y="174" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">立刻发射给空闲 ALU</text><line x1="694" y1="190" x2="822" y2="190" style="stroke:var(--rule);stroke-width:1"/><text x="758" y="212" text-anchor="middle" font-size="11.5" style="fill:var(--ink-2)">MUL 因 P31 未齐，</text><text x="758" y="228" text-anchor="middle" font-size="11.5" style="fill:var(--ink-2)">留在队列里继续等</text><text x="430" y="278" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">发现没？<tspan font-weight="bold" style="fill:var(--ink)">MSHR、LSQ、Issue Queue</tspan> 在硬件上全是同一个套路：<tspan font-weight="bold" style="fill:var(--accent)">小型寄存器表 + CAM 并行广播匹配</tspan>！</text><text x="430" y="298" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">区别只在于广播的 Key 不同：MSHR 广播块地址合并缺失 · LSQ 广播访存地址做前递 · Issue Queue 广播物理寄存器号唤醒指令。</text></g></svg>
<!-- vl-svg-end -->
