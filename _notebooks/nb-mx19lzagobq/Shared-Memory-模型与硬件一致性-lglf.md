---
id: nmxmkxyiolglf
title: Shared Memory 模型与硬件一致性
summary: 厘清软件层共享内存契约与硬件层靠 Bus/NoC 及缓存一致性协议兑现该契约的因果链与演进权衡。
tags: [Shared Memory, Cache Coherence, Multicore, ECE 320]
sourceTopic: mxmdtkrzm0x
sourceTitle: 多核处理器与共享内存架构
sourceQa: mxmkpl2n1lxs
sourceThread: mxmghtgc0a06
createdAt: "2026-12-14T01:14:19.776Z"
updatedAt: "2026-12-14T01:14:19.776Z"
---

## 核心定位

**Shared Memory Programming Model（共享内存编程模型）**本质上是软件提给硬件的**契约**：程序员只需用普通的 `load` / `store` 读写同一地址即可完成线程通信；而硬件层则必须通过**片上互连（Bus / NoC）+ Cache Coherence Protocol（缓存一致性协议）**，在各自拥有私有缓存的多核芯片上，把“大家读到同一份数据”的假象兑现出来。

## 结构骨架

- **软件层契约（甲方需求）**
  - `Shared Memory Programming Model` -> 屏蔽底层硬件形态。无论底层是单核分时复用、硬件多线程还是真多核，只要兑现共享承诺，同一份多线程代码无需修改即可运行。
- **硬件层分裂（性能倒逼的副作用）**
  - `Main Memory（DRAM 主存）` 延迟极高 -> 多核每次都排队访问主存会导致性能崩盘。
  - 被迫为每个核心配备 `Private Cache（私有缓存）` -> 各核抄录数据副本后，物理上的“同一份数据”发生版本分裂（如 Core 0 把 `A` 从 `500` 改为 `400`，Core 1 缓存中仍留着旧值 `500`）。
- **硬件层缝合（乙方兑现）**
  - **通信公路**：`Shared Bus（共享总线）` 或 `NoC（Network-on-Chip，片上网络）` -> 负责在核心之间传话和搬运数据。
  - **交通规矩**：`Cache Coherence Protocol（缓存一致性协议，如 MESI）` -> 规定写数据前必须通过公路通知其他持有副本的核心将旧值作废（Invalidate），重新维持逻辑上的统一视图。

## 关键权衡（Tradeoffs）

芯片内“公路形态”直接决定了一致性协议的喊话方式，形成两大硬件流派：

| 方案组合 | 适用规模 | 通知方式 | 核心优势 | 主要瓶颈 |
| :--- | :--- | :--- | :--- | :--- |
| **Shared Bus + Snooping（监听协议）** | 核少（如 2～8 核） | 公共大喇叭广播：写操作喊一嗓子，所有核同时监听并作废旧副本 | 设计简单、响应快、无额外记账开销 | 核数增多后总线带宽瞬间堵死，无法扩展 |
| **NoC + Directory（目录协议）** | 核多（几十～上百核） | 点对点发私信：Home 节点的 **Directory（目录）** 记账谁有副本，只通知相关核心 | 消除全员广播风暴，高核数下扩展性极佳 | 目录存储占用面积、查询与转发引入额外延迟 |

## 避坑与边界

- **别把 Programming Model 当成硬件本身**：`Shared Memory Programming Model` 是软件层面的编程接口与语义承诺，硬件课频繁提及它，是因为硬件微架构必须围绕这份“甲方需求”去设计兑现机制。
- **物理上连同一块 DRAM ≠ 天然一致**：不是把多个核接到同一根内存条就万事大吉了；真正破坏一致性的是为了遮掩 DRAM 延迟而不得不引入的 `Private Cache`。

## 10 秒自测

1. 既然所有核心物理上都连着同一块 Main Memory（DRAM），为什么硬件层还是必须配 Bus/NoC 和 Cache Coherence Protocol？
2. 为什么核心数量从 4 核扩大到 64 核时，Snooping 协议会失效，必须换成 Directory 协议？

<details>
<summary>点击核对要点</summary>

1. 因为 DRAM 太慢，每个核必须加 **Private Cache** 存放数据副本；副本一多就会出现新旧值分裂，破坏上层共享内存契约，因此必须靠 **Bus/NoC** 传话 + **Cache Coherence Protocol** 通知作废旧副本，重新缝合出“同一份内存”的假象。
2. **Snooping** 依赖 **Shared Bus** 做全员广播，核数一多总线带宽会被广播消息彻底堵死；**NoC + Directory** 通过目录记录副本归属，只点对点通知持有该数据副本的核心，从而解决扩展性瓶颈。

</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 460"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink)"/></marker><marker id="arr-accent" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--accent)"/></marker></defs><rect x="24" y="12" width="672" height="80" rx="10" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:2"/><text x="42" y="42" font-size="16" font-weight="bold" style="fill:var(--ink)">软件层契约：Shared Memory Programming Model（共享内存编程模型）</text><text x="42" y="70" font-size="14" style="fill:var(--ink-2)">程序员看到的统一世界：各线程直接用 load 和 store 读写同一块内存，不管底层怎么搬数据</text><line x1="24" y1="112" x2="696" y2="112" style="stroke:var(--ink-3);stroke-width:1.5;stroke-dasharray:6,4"/><rect x="155" y="98" width="410" height="28" rx="14" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="360" y="117" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">上层只按“共享”写代码，底层硬件负责把“共享”兑现</text><rect x="24" y="132" width="672" height="316" rx="10" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.5"/><text x="42" y="158" font-size="16" font-weight="bold" style="fill:var(--ink)">硬件层兑现：Shared Memory Multiprocessor（共享内存多核硬件）</text><rect x="44" y="172" width="270" height="96" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="60" y="196" font-size="15" font-weight="bold" style="fill:var(--ink)">Core 0（核心 0）</text><rect x="58" y="206" width="242" height="50" rx="6" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="70" y="226" font-size="14" style="fill:var(--ink-2)">Private Cache（私有缓存）</text><text x="70" y="246" font-size="14" font-weight="bold" style="fill:var(--ink)">地址 A 刚被改成 400（最新）</text><rect x="406" y="172" width="270" height="96" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="422" y="196" font-size="15" font-weight="bold" style="fill:var(--ink)">Core 1（核心 1）</text><rect x="420" y="206" width="242" height="50" rx="6" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.5"/><text x="432" y="226" font-size="14" style="fill:var(--ink-2)">Private Cache（私有缓存）</text><text x="432" y="246" font-size="14" font-weight="bold" style="fill:var(--r-contrast)">地址 A 旧值 500 已被作废</text><line x1="96" y1="268" x2="96" y2="338" style="stroke:var(--accent);stroke-width:2" marker-start="url(#arr-accent)" marker-end="url(#arr-accent)"/><line x1="624" y1="268" x2="624" y2="338" style="stroke:var(--accent);stroke-width:2" marker-start="url(#arr-accent)" marker-end="url(#arr-accent)"/><path d="M 210 268 L 210 282" style="stroke:var(--ink);stroke-width:1.8;fill:none" marker-end="url(#arr)"/><path d="M 510 282 L 510 268" style="stroke:var(--ink);stroke-width:1.8;fill:none" marker-end="url(#arr)"/><rect x="120" y="282" width="480" height="46" rx="8" style="fill:var(--marker);stroke:var(--ink);stroke-width:1.5"/><text x="360" y="301" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Cache Coherence Protocol（缓存一致性协议，如 MESI）</text><text x="360" y="320" text-anchor="middle" font-size="14" style="fill:var(--ink)">Core 0 喊话：“我要改地址 A，Core 1 立刻作废旧副本！”</text><rect x="44" y="340" width="632" height="42" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="360" y="366" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Shared Bus 或 NoC（硬件总线或片上网络）：负责传话与运数据的公路</text><line x1="360" y1="382" x2="360" y2="396" style="stroke:var(--ink);stroke-width:2" marker-start="url(#arr)" marker-end="url(#arr)"/><rect x="140" y="398" width="440" height="38" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="360" y="422" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Shared Main Memory（物理主存 DRAM）：统一的地址底座</text></svg>
<!-- vl-svg-end -->
