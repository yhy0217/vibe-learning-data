---
id: nmxmm9e9n67n1
title: Directory-Based 缓存一致性流程
summary: 通过地址映射定位 Home Node 并查 Directory 表点对点通信，实现多核无广播的强同步缓存一致性。
tags: [Cache Coherence, Directory Protocol, Home Node, 多核架构]
sourceTopic: mxmdtkrzm0x
sourceTitle: 多核处理器与共享内存架构
sourceQa: mxmm6j7ms9uc
sourceThread: mxmghtgc0a06
createdAt: "2026-12-14T01:51:13.019Z"
updatedAt: "2026-12-14T01:51:13.019Z"
---

## 核心定位

解决多核处理器在核数增多（如 64 核）时，传统总线广播（Snooping）导致互连带宽爆炸的扩展性瓶颈。本质是**用查“户口本”代替全员喊话**：每个内存地址固定归属一个 **Home Node（归属节点）**，由它维护 **Directory（目录表）**，精准记录谁缓存了副本，全程点对点通信。

## 结构骨架

以共享变量 `A = 500`、按 `Addr % 4 = 3` 映射到 **Node 3（Home Node）** 为例，完整读写生命周期如下：

1. **静态定位 Home Node（无广播寻址）**
   - 任意核心访问 `A` 时，直接按地址哈希/取模算出 Home Node = Node 3，请求直奔 Node 3，不打扰其他核。
2. **共享读（Core 0 读 `A`）**
   - `Core 0 -> Node 3`：发读请求，取回主存值 `500` 存入私有缓存。
   - `Directory 更新`：`Sharers = [Core 0]`。
3. **独占写（Core 1 改 `A = 400`）**
   - `Core 1 -> Node 3`：私信申请独占写权限（`GetM` / Get Modified）。
   - `Node 3 -> Core 0`：查目录得知仅 Core 0 有副本，只发点对点 **Invalidate（作废通知）**。
   - `Core 0 -> Node 3`：作废本地旧值 `500`，回传 **Ack（确认回执）**。
   - `放行写入`：Node 3 收齐所有 Ack 后，更新目录为 `Owner = Core 1`，授权 Core 1 写入 `400`。
4. **读脏数据转发（Core 2 随后读 `A`）**
   - `Core 2 -> Node 3`：同样按地址直奔 Home Node。
   - `Node 3 -> Core 1`：查目录见 `Owner = Core 1`，知道主存里的 `500` 已过时，于是私信转发请求给 Core 1，由 Core 1 把最新值 `400` 交出。

## 关键权衡（Tradeoffs）

| 维度 | Directory-Based（目录协议） | Snooping（总线嗅探广播） |
| :--- | :--- | :--- |
| **通信方式** | 点对点私信，全程零广播 | 全芯片总线广播，所有核监听 |
| **多核扩展性** | 极佳（64 核下无关核心丝毫不受打扰） | 差（核数一多，广播带宽立刻打满） |
| **单次访问延迟** | 略高（需先跳到 Home Node 查目录，必要时再转发） | 低（核少时一跳直达） |
| **硬件开销** | 需额外片上存储空间维护 Directory 表 | 无需目录表，但依赖高带宽共享总线 |

## 避坑与边界

- **强同步协调，绝不是异步队列**：Home Node 发出 `Invalidate` 后，**必须等所有共享者回传 `Ack` 收齐**才能放行写权限（不像异步 Kafka 发完就不管），否则新旧值并存会破坏一致性。
- **Home Node 主存不一定是最新的**：一旦某核成为独占 `Owner`（Modified 态），最新值只存在于 Owner 的私有缓存中；后续读请求仍先找 Home Node，但由 Home Node 查表转发给 Owner 拿数，不能直接读过时的主存。
- **找 Home Node 不靠广播问路**：归属关系由物理地址直接算出来（地址分片），所以哪怕第一次访问也能点对点直达。

## 10 秒自测

1. Core 1 申请把 `A` 改成 `400` 时，如果芯片上有 64 个核且只有 Core 0 读过 `A`，为什么其他 62 个核完全不受影响？Node 3 为什么不能发完 `Invalidate` 就立刻让 Core 1 写？
<details><summary>点击核对要点</summary>
因为地址分片让请求直奔 Home Node，且 Home Node 查 Directory 只给共享列表里的 Core 0 发点对点作废通知，全程零广播。必须等 Core 0 回传 Ack 确认旧副本已彻底作废后才能放行写入，这是强同步保证，防止出现“一边在写新值、一边还能读到旧值”的数据撕裂。
</details>

2. Core 1 改完 `A = 400` 后，Core 2 来读 `A`，Home Node（Node 3）为什么不直接把主存里的 `500` 给 Core 2？
<details><summary>点击核对要点</summary>
Home Node 查目录看到状态是 <code>Owner = Core 1</code>，说明主存里的 <code>500</code> 已经过期、最新数据在 Core 1 的私有缓存里，因此必须把读请求点对点转发给 Core 1，让它交出最新的 <code>400</code>。
</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 600 468" xmlns="http://www.w3.org/2000/svg"><defs><marker id="ab" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--accent)"/></marker><marker id="ar" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--r-contrast)"/></marker><marker id="ag" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--ok)"/></marker></defs><line x1="314" y1="14" x2="314" y2="454" style="stroke:var(--rule);stroke-width:1.2;stroke-dasharray:4,4"/><rect x="16" y="22" width="132" height="86" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="82" y="44" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Core 0</text><rect x="24" y="54" width="116" height="44" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1"/><g data-step="1-1"><text x="82" y="81" text-anchor="middle" font-size="13" style="fill:var(--ink-3)">私有缓存：空</text></g><g data-step="2-4"><rect x="24" y="54" width="116" height="44" rx="6" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="82" y="73" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--accent)">A = 500</text><text x="82" y="91" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">状态 S（只读）</text></g><g data-step="5"><rect x="24" y="54" width="116" height="44" rx="6" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.5;stroke-dasharray:4,3"/><text x="82" y="73" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">A 已作废</text><text x="82" y="91" text-anchor="middle" font-size="12" style="fill:var(--ink-3)">状态 I（无效）</text></g><rect x="172" y="22" width="132" height="86" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="238" y="44" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Core 1</text><rect x="180" y="54" width="116" height="44" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1"/><g data-step="1-2"><text x="238" y="81" text-anchor="middle" font-size="13" style="fill:var(--ink-3)">私有缓存：空</text></g><g data-step="3-5"><rect x="180" y="54" width="116" height="44" rx="6" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="238" y="73" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--accent)">想写 A = 400</text><text x="238" y="91" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">等待管家放行...</text></g><g data-step="6"><rect x="180" y="54" width="116" height="44" rx="6" style="fill:var(--accent-soft);stroke:var(--ok);stroke-width:2"/><text x="238" y="73" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ok)">A = 400</text><text x="238" y="91" text-anchor="middle" font-size="12" style="fill:var(--ink)">状态 M（独占脏）</text></g><rect x="16" y="284" width="288" height="164" rx="10" style="fill:var(--paper);stroke:var(--ink);stroke-width:1.5"/><text x="160" y="308" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Node 3（地址 A 的 Home Node）</text><rect x="28" y="320" width="264" height="34" rx="6" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.2"/><text x="160" y="342" text-anchor="middle" font-size="13" style="fill:var(--ink)">物理主存分片：地址 A = 500</text><rect x="28" y="364" width="264" height="72" rx="6" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.2"/><text x="160" y="384" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Directory（A 的户口本记录）</text><g data-step="1-1"><rect x="36" y="394" width="248" height="32" rx="4" style="fill:var(--code-bg)"/><text x="160" y="415" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">状态: I（无人缓存）| 持有者: 无</text></g><g data-step="2-5"><rect x="36" y="394" width="248" height="32" rx="4" style="fill:var(--accent-soft)"/><text x="160" y="415" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">状态: S | 共享者: [Core 0]</text></g><g data-step="6"><rect x="36" y="394" width="248" height="32" rx="4" style="fill:var(--marker)"/><text x="160" y="415" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">状态: M | Owner: Core 1</text></g><rect data-step="1-1" x="12" y="280" width="296" height="172" rx="12" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><g data-step="2-2"><line x1="82" y1="112" x2="82" y2="279" style="stroke:var(--accent);stroke-width:2.2" marker-end="url(#ab)" marker-start="url(#ab)"/><text x="90" y="190" font-size="13" font-weight="bold" style="fill:var(--accent)">GetS(A) 拿回 500</text><rect x="20" y="50" width="124" height="52" rx="8" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-step="3-5"><line x1="238" y1="112" x2="238" y2="279" style="stroke:var(--accent);stroke-width:2.2" marker-end="url(#ab)"/><text x="244" y="188" font-size="13" font-weight="bold" style="fill:var(--accent)">GetM(A)</text><text x="244" y="206" font-size="12" style="fill:var(--ink-2)">申请写权</text></g><rect data-step="3-3" x="176" y="50" width="124" height="52" rx="8" style="fill:none;stroke:var(--marker);stroke-width:3"/><g data-step="4-5"><line x1="60" y1="280" x2="60" y2="114" style="stroke:var(--r-contrast);stroke-width:2.2" marker-end="url(#ar)"/><text x="68" y="164" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">Invalidate(A)</text><text x="68" y="181" font-size="12" style="fill:var(--r-contrast)">只通知 Core 0</text></g><rect data-step="4-4" x="32" y="390" width="256" height="40" rx="6" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><g data-step="5-5"><line x1="118" y1="112" x2="118" y2="279" style="stroke:var(--ok);stroke-width:2.2" marker-end="url(#ag)"/><text x="126" y="230" font-size="13" font-weight="bold" style="fill:var(--ok)">Ack</text><text x="126" y="247" font-size="12" style="fill:var(--ok)">已作废</text><rect x="20" y="50" width="124" height="52" rx="8" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-step="6"><line x1="238" y1="280" x2="238" y2="114" style="stroke:var(--ok);stroke-width:2.5" marker-end="url(#ag)"/><text x="246" y="190" font-size="13" font-weight="bold" style="fill:var(--ok)">放行</text><text x="246" y="208" font-size="12" style="fill:var(--ok)">授予 M 态</text></g><rect data-step="6-6" x="176" y="50" width="124" height="52" rx="8" style="fill:none;stroke:var(--marker);stroke-width:3"/><g data-say="1" font-size="15.5" style="fill:var(--ink)"><text x="326" y="32">按地址分片规则（地址%4=3），</text><text x="326" y="53"><tspan font-weight="bold">Node 3</tspan> 固定是 A 的 <tspan font-weight="bold">Home Node</tspan>，</text><text x="326" y="74">保管主存 A=500 和 A 的目录行。</text></g><g data-say="2" font-size="15.5" style="fill:var(--ink)"><text x="326" y="106">Core 0 要读 A，算地址直奔</text><text x="326" y="127">Node 3 拿回 500 存进私有缓存；</text><text x="326" y="148">目录记下：共享者 = [Core 0]。</text></g><g data-say="3" font-size="15.5" style="fill:var(--ink)"><text x="326" y="180">Core 1 想把 A 改成 400，也只</text><text x="326" y="201">私信 Node 3 申请独占写权限</text><text x="326" y="222">（<tspan font-weight="bold">GetM</tspan>），绝不向全芯片广播。</text></g><g data-say="4" font-size="15.5" style="fill:var(--ink)"><text x="326" y="254">Node 3 查 <tspan font-weight="bold">Directory</tspan> 发现只有</text><text x="326" y="275">Core 0 有副本，于是只给 Core 0</text><text x="326" y="296">发点对点 <tspan font-weight="bold">Invalidate</tspan> 作废通知。</text></g><g data-say="5" font-size="15.5" style="fill:var(--ink)"><text x="326" y="328">Core 0 作废旧值 500，并回传</text><text x="326" y="349"><tspan font-weight="bold">Ack</tspan> 确认——这就是为什么它是</text><text x="326" y="370">强同步协调，不像异步 Kafka。</text></g><g data-say="6" font-size="15.5" style="fill:var(--ink)"><text x="326" y="402">收齐 Ack 后，Node 3 放行并把</text><text x="326" y="423">目录改为 <tspan font-weight="bold">Owner = Core 1</tspan>；</text><text x="326" y="444">Core 1 安心写入 400，全程零广播！</text></g></svg>
<!-- vl-svg-end -->
