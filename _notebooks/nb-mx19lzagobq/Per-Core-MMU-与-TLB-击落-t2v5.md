---
id: nmxaoulejt2v5
title: Per-Core MMU 与 TLB 击落
summary: MMU/TLB 为每核私有，保障进程隔离与低延迟翻译，代价是改共享页表时需做 TLB Shootdown。
tags: [MMU, TLB Shootdown, 多核架构, 虚拟内存]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mxao8v63e2cj
sourceThread: mx57abouuvo6
createdAt: "2026-12-05T17:30:27.163Z"
updatedAt: "2026-12-05T17:30:27.163Z"
---

## 核心定位
**MMU（Memory Management Unit，内存管理单元）与 TLB（Translation Lookaside Buffer，转译后备缓冲器）是每核私有（Per-Core）的**，直接集成在每个 CPU Core 内部，而非像 L3 Cache 那样多核共享。它同时解决**多进程地址空间隔离**与**每拍高频地址翻译的低延迟瓶颈**。

## 结构骨架
- **片上布局（On-Die Hierarchy）**
  - **Core 私有层**：独立 `MMU` + 独立 `TLB` + 独立页表基址寄存器（如 x86 `CR3` / ARM `TTBR`），支撑不同核心同一时刻并行运行不同进程。
  - **多核共享层**：`L3 Cache`（LLC，末级缓存）等片上共享资源，位于 Core 外部。
- **跨核同步链路：TLB Shootdown（TLB 击落）**
  1. **页表变更**：OS 在 Core 0 上修改多线程共享内存的页表映射或权限（如 `mprotect` / `munmap`）。
  2. **本地失效**：仅清空 Core 0 私有 TLB 中的旧翻译（无法覆盖其他核心）。
  3. **跨核击落**：Core 0 向运行同一进程的其他核心发送 **IPI（Inter-Processor Interrupt，核间中断）**，强制它们删除各自私有 TLB 中的过期表项。

## 关键权衡（Tradeoffs）

| 架构方案 | 翻译延迟与吞吐 | 进程地址隔离 | 多核一致性代价 |
| :--- | :--- | :--- | :--- |
| **Per-Core MMU/TLB（实际采用）** | 极低延迟，每核每拍可并发多次翻译，无共享端口拥堵 | 天然隔离，各核持有独立页表基址寄存器与 TLB | **高**：改共享页表需发 IPI 执行 TLB Shootdown |
| **Shared MMU（假设方案）** | 延迟高、多核争抢翻译端口，直接卡死流水线 | 需额外维护复杂的跨核上下文隔离 | 较低（集中失效） |

## 避坑与边界
- **误区：把 MMU 当成和 L3 Cache 一样的多核共享模块**。L3 Cache 是末级缓冲，可以容忍跨核访问延迟；MMU 位于访存最前端，每核每拍都要高频查表，绝不能多核挤一个共享入口。
- **单核清 TLB ≠ 多核一致**：同一多线程程序在多核并行时，只清空本核 TLB 会让其他核心继续命中旧映射/旧权限（Stale Entry），必须执行跨核 TLB Shootdown。
- **多核性能开销**：在核数较多的系统上，频繁修改共享内存页表权限或解除映射会放大 IPI 同步成本。

## 10 秒自测
1. **为什么现代多核 CPU 不像 L3 Cache 那样把 MMU 做成多核共享？**
<details><summary>点击核对要点</summary>两个原因：① 不同 Core 同一时刻可能跑不同进程，地址映射不同，需要独立的页表基址寄存器与 TLB；② 每个 Core 每拍都要做多次地址翻译，共享 MMU 会导致严重延迟与端口拥堵，直接卡死流水线。</details>

2. **多线程共享同一份页表时，为什么 OS 修改权限后不能只清空当前核心的 TLB？**
<details><summary>点击核对要点</summary>因为每个 Core 的 MMU/TLB 都是私有的，修改共享页表后，其他核心的私有 TLB 中仍保留旧翻译，必须发送核间中断（IPI）触发 TLB Shootdown，逼它们一并删除旧表项。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 356" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L8,5 L0,9 z" style="fill:var(--ink-2)"/></marker></defs><rect x="14" y="12" width="692" height="332" rx="12" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.8"/><text x="30" y="36" font-size="16" font-weight="bold" style="fill:var(--ink)">CPU Die（处理器裸片内部布局）</text><rect x="30" y="48" width="320" height="168" rx="10" style="fill:var(--paper);stroke:var(--accent);stroke-width:1.6"/><text x="42" y="70" font-size="15" font-weight="bold" style="fill:var(--accent)">Core 0（独立核心，正在跑进程 A）</text><rect x="42" y="82" width="154" height="122" rx="8" style="fill:var(--accent-soft);stroke:var(--marker);stroke-width:2.8"/><text x="119" y="105" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">私有 MMU</text><text x="119" y="127" text-anchor="middle" font-size="13.5" style="fill:var(--ink)">iTLB / dTLB</text><text x="119" y="147" text-anchor="middle" font-size="13.5" style="fill:var(--ink)">Page Table Walker</text><text x="119" y="167" text-anchor="middle" font-size="13.5" style="fill:var(--ink)">独立的 satp / CR3</text><text x="119" y="191" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">只管本核地址翻译</text><rect x="208" y="82" width="130" height="54" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.4"/><text x="273" y="105" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">流水线执行单元</text><text x="273" y="125" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">每拍发出虚拟地址</text><rect x="208" y="148" width="130" height="56" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.4"/><text x="273" y="171" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">私有 L1 / L2</text><text x="273" y="192" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">存本核指令与数据</text><rect x="370" y="48" width="320" height="168" rx="10" style="fill:var(--paper);stroke:var(--accent);stroke-width:1.6"/><text x="382" y="70" font-size="15" font-weight="bold" style="fill:var(--accent)">Core 1（独立核心，正在跑进程 B）</text><rect x="382" y="82" width="154" height="122" rx="8" style="fill:var(--accent-soft);stroke:var(--marker);stroke-width:2.8"/><text x="459" y="105" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">私有 MMU</text><text x="459" y="127" text-anchor="middle" font-size="13.5" style="fill:var(--ink)">iTLB / dTLB</text><text x="459" y="147" text-anchor="middle" font-size="13.5" style="fill:var(--ink)">Page Table Walker</text><text x="459" y="167" text-anchor="middle" font-size="13.5" style="fill:var(--ink)">独立的 satp / CR3</text><text x="459" y="191" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">与 Core 0 互不干扰</text><rect x="548" y="82" width="130" height="54" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.4"/><text x="613" y="105" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">流水线执行单元</text><text x="613" y="125" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">每拍发出虚拟地址</text><rect x="548" y="148" width="130" height="56" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.4"/><text x="613" y="171" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">私有 L1 / L2</text><text x="613" y="192" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">存本核指令与数据</text><line x1="190" y1="216" x2="190" y2="234" style="stroke:var(--ink-2);stroke-width:2" marker-end="url(#arr)" marker-start="url(#arr)"/><line x1="530" y1="216" x2="530" y2="234" style="stroke:var(--ink-2);stroke-width:2" marker-end="url(#arr)" marker-start="url(#arr)"/><rect x="30" y="236" width="660" height="94" rx="10" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.6;stroke-dasharray:6,4"/><text x="44" y="256" font-size="14" font-weight="bold" style="fill:var(--ink-2)">Uncore（多核共享区域，所有核心通过片上互联连到这里）</text><rect x="44" y="266" width="204" height="52" rx="8" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.4"/><text x="146" y="288" text-anchor="middle" font-size="14.5" font-weight="bold" style="fill:var(--ink)">L3 Cache</text><text x="146" y="308" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">多核共享的末级缓存</text><rect x="260" y="266" width="204" height="52" rx="8" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.4"/><text x="362" y="288" text-anchor="middle" font-size="14.5" font-weight="bold" style="fill:var(--ink)">Memory Controller</text><text x="362" y="308" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">多核共享，对外连接 DRAM</text><rect x="476" y="266" width="200" height="52" rx="8" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.4"/><text x="576" y="288" text-anchor="middle" font-size="14.5" font-weight="bold" style="fill:var(--ink)">IOMMU</text><text x="576" y="308" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">专给显卡与网卡翻译地址</text></svg>
<!-- vl-svg-end -->
