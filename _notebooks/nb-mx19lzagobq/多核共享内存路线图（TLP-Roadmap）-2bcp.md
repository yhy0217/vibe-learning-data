---
id: nmxmid5eh2bcp
title: 多核共享内存路线图（TLP Roadmap）
summary: 串联多核共享内存的完整因果链：从TLP动机出发，经三种硬件形态，依次解决同步、缓存一致性与内存序三大核心坑。
tags: [Multicore, TLP, Shared Memory, ECE 320]
sourceTopic: mxmdtkrzm0x
sourceTitle: 多核处理器与共享内存架构
sourceQa: mxmhzoh6rde7
sourceThread: mxmghtgc0a06
sourceSelection: "Thread-level parallelism (TLP，线程级并行)：先给动机——单核压榨不动了，得靠跑多个线程来提速。\nShared memory model（共享内存模型）：再定协作方式和三种落地形态——单核分时复用（Multiplexed uniprocessor）、硬件多线程（Hardware multithreading）、真多核（Multiprocessing）。\nSynchronization（同步）：填第一个坑——多线程同时改共享内存会撞车，必须用硬件原子指令造出 Lock（锁），并避开锁的性能坑（Locking gotchas）。\nCache coherence（缓存一致性）：填第二个坑——为提速给每个核加了私有缓存，导致同一地址各核副本对不上，必须用 Bus-based（总线监听） 或 Directory（目录协议） 统一数据。\nMemory consistency models（内存一致性模型）：填第三个坑——单个地址同步了还不够，CPU 为提速做乱序和写缓冲会让多个地址的读写顺序乱套，最后用内存模型定下软硬件契约。"
createdAt: "2026-12-14T00:02:09.689Z"
updatedAt: "2026-12-14T00:02:09.689Z"
---

## 核心定位

当单核微架构（ILP）已经压榨到极限，处理器必须转向 **Thread-level parallelism (TLP，线程级并行)** 来继续提速。这套路线图按**「立目标 → 定架构 → 逐个填坑」**的因果链，串联起多核共用同一块主存时必然遇到的三大底层难题。

## 结构骨架

- **Stage 1 · 动机：Thread-level parallelism (TLP，线程级并行)**
  - 单核提速见顶，改为同时跑多个线程来换取吞吐量与性能。
- **Stage 2 · 协作架构：Shared memory model（共享内存模型）**
  - 多个线程通过读写同一片共享地址空间通信，硬件上有三种递进形态：
    - `Multiplexed uniprocessor`（单核分时复用）
    - `Hardware multithreading`（硬件多线程）
    - `Multiprocessing`（真多核）
- **Stage 3 · 填第一个坑：Synchronization（同步）**
  - 多线程并发写共享内存会撞车 → 借助硬件原子指令构造 **Lock（锁）**，并规避 **Locking gotchas（锁的性能坑）**。
- **Stage 4 · 填第二个坑：Cache coherence（缓存一致性）**
  - 为提速给每个核配了私有缓存，导致同一地址各核副本不一致 → 用 **Bus-based（总线监听）** 或 **Directory（目录协议）** 统一副本。
- **Stage 5 · 填第三个坑：Memory consistency models（内存一致性模型）**
  - 单个地址同步了仍不够，CPU 乱序执行和写缓冲会打乱多地址间的读写顺序 → 用内存模型定下软硬件契约。

## 关键权衡（Tradeoffs）

| 维度 | 方案对比 | 核心取舍 |
| :--- | :--- | :--- |
| **共享内存落地形态** | `Multiplexed uniprocessor` → `Hardware multithreading` → `Multiprocessing` | 硬件面积与功耗逐级上升，换取更高的真实并发度与吞吐量 |
| **缓存一致性协议** | `Bus-based（总线监听）` vs `Directory（目录协议）` | 总线监听实现直接但受广播带宽限制；目录协议消除广播瓶颈、可扩展性更好，但硬件状态与复杂度更高 |

## 避坑与边界

- **别把 Cache Coherence 和 Memory Consistency 混为一谈**：Coherence 只保证**单个地址**在各核私有缓存里的副本一致；Consistency 管的是**多个不同地址**之间读写操作的可见顺序。
- **共享内存是模型，不等同于物理多核**：单核分时复用、硬件多线程、真多核都能实现共享内存模型，只是底层并发程度不同。
- **锁不是纯软件问题，也不是加上就万事大吉**：构造可靠的 Lock 必须靠硬件原子指令兜底，且高竞争下极易触发 Locking gotchas（性能反降）。

## 10 秒自测

1. 既然已经有了 Cache Coherence（缓存一致性），为什么还需要 Memory Consistency Models（内存一致性模型）？
<details><summary>点击核对要点</summary>Cache Coherence 只管「单个地址」的各核缓存副本对不对得上；而 CPU 的乱序执行和写缓冲会打乱「多个不同地址」之间的读写先后顺序，必须靠 Memory Consistency Model 定下软硬件契约来规范全局可见顺序。</details>

2. 这张路线图里，为什么 Synchronization、Cache Coherence、Memory Consistency 是一步扣一步出现的？
<details><summary>点击核对要点</summary>先引入共享内存多线程，立刻出现并发写撞车（需要 Synchronization）；接着为了性能加私有缓存，导致同地址副本分裂（需要 Cache Coherence）；最后为了性能做乱序与写缓冲，导致多地址读写顺序乱套（需要 Memory Consistency）。</details>
