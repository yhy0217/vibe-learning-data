---
id: nmxowd9jl1d43
title: "锁的硬件内存本质（Lock & Cache）"
summary: 锁本质是普通内存变量而非专用硬件，抢锁/放锁走内存子系统，受 Cache Coherence 与一致性模型共同约束。
tags: [Lock, Cache Coherence, Memory Consistency, RISC-V]
sourceTopic: mxobruum4gu
sourceTitle: RISC-V 流水线与分支预测
sourceQa: mxow9ks680vc
sourceThread: mxoulrgyrnyn
createdAt: "2026-12-15T16:09:42.033Z"
updatedAt: "2026-12-15T16:09:42.033Z"
---

## 核心定位

硬件中不存在专用的「锁电路」，**Lock（锁）在内存里本质就是一个普通整型变量**（例如地址 `0x2000` 处的 4 字节：`0` 表示空闲，`1` 表示被占）。正因为抢锁与放锁本质上是对该地址做 **Load / Store（内存读写）**，它自然串联起了 **Cache Coherence（缓存一致性）** 与 **Memory Consistency（内存一致性模型）**。

## 结构骨架

抢锁与放锁均流经完整的 **Memory Subsystem（内存子系统 = Store Buffer + Cache + Coherence + DRAM）**：

- **指令与数据层（地址完全平等）**
  - 硬件眼中，锁地址（`0x2000`）与共享数据地址（`0x1000`）地位完全平等，不知道谁在保护谁。
  - **抢锁（Acquire）**：存在多核写竞争，需用原子读改写指令（如 RISC-V 的 `LR / SC`）将 `0` 改为 `1`。
  - **放锁（Release）**：持锁核独占修改权、无竞争，只需一条普通写指令（如 `sw x0, (a0)`）写回 `0`，无需 `LR / SC`。
- **一致性层（Cache Coherence）**
  - 改写锁变量必须先改本核 **L1 Cache**，触发 **MSI / MESI / MOESI** 协议的 `GetM / Invalidate` 请求。
  - `LR / SC` 正是直接复用这套协议的独占态 **M（Modified）**，通过监听缓存行是否被其他核抢占来判断是否有人插队。
- **定序层（Memory Consistency）**
  - **Store Buffer（写缓冲区）** 与乱序执行单元可能把临界区数据读写重排到锁操作之外。
  - 必须由软件显式加上 **`.aq` / `.rl`** 或 **`FENCE`**，强制约束锁变量与共享数据的访问顺序。

## 关键权衡（Tradeoffs）

在主流 **Write-Back（写回）** 缓存下，不同一致性协议处理高并发锁交接（Core A 放锁 → Core B 发 `GetM` 抢锁）的权衡：

| 协议方案 | 放锁（`sw`）落点 | 抢锁（`GetM`）交接路径 | 核心权衡 |
| :--- | :--- | :--- | :--- |
| **经典 MSI** | 改本核 L1 Cache（`M` 态） | Cache-to-Cache 传给 Core B，同时**顺带写回主存 DRAM** | 状态机简单，但高频抢锁仍会产生多余的 DRAM 写回流量 |
| **MOESI（带 `O` 态）** | 改本核 L1 Cache（`M` 态） | 直接 **Cache-to-Cache Transfer（缓存间直传）**，**不写回 DRAM** | 协议状态更复杂，但高并发锁传递全在核间 Cache 完成，延迟最低 |

## 避坑与边界

- **「写内存」≠「写主存（DRAM）」**：架构逻辑上抢锁/放锁属于写 Memory，但物理上在 Write-Back + MESI/MOESI 下，放锁改完 L1 Cache（`M` 态）即算完成（DRAM 里仍是旧值 `1`）；下一核抢锁时靠核间直传拿最新值 `0`，几乎不落盘到慢速 DRAM。
- **放锁不用 `LR / SC`，但不能省去定序约束**：放锁无多核写竞争，普通 `sw` 即可；但必须配合 `.rl` 或 `FENCE`，防止临界区的数据写入还滞留在 Store Buffer 里、锁就先对外释放了。
- **Coherence 管不了跨地址保序**：MESI 只保证单个地址（如 `0x2000` 自身）的多核视图一致；锁（`0x2000`）与共享数据（`0x1000`）之间的先后顺序，必须靠 Memory Consistency（`.aq` / `.rl` / `FENCE`）来守住。

## 10 秒自测

1. 既然 Cache Coherence（如 MESI）已经保证了多核缓存一致，为什么写自旋锁时还必须加 `.aq` / `.rl` 或 `FENCE`？

<details><summary>点击核对要点</summary>

Cache Coherence 只负责**同一个内存地址**在多核间的一致性；硬件的 Store Buffer 和乱序执行单元并不知道锁地址（`0x2000`）在保护共享数据（`0x1000`），可能把临界区读写重排到锁外面。必须靠 `.aq` / `.rl` 或 `FENCE` 在 Memory Consistency 层面强制保序。

</details>

2. Core A 放锁执行 `sw x0, (a0)` 时，主存 DRAM 会立刻更新为 `0` 吗？Core B 抢锁时从哪拿到最新的 `0`？

<details><summary>点击核对要点</summary>

不会立刻写回 DRAM。在 Write-Back + MESI/MOESI 下，Core A 只需在本地 L1 Cache（`M` 态）写入 `0`；当 Core B 抢锁发出 `GetM` 时，Core A 监听到总线请求，通过 **Cache-to-Cache Transfer** 直接把最新的 `0` 交给 Core B（在 MOESI 中甚至完全不用写回 DRAM）。

</details>
