---
id: nmx9r0bq17f83
title: Stack Frame 物理连续性与空间局部性
summary: 拆解栈帧从虚拟地址到 4 KB 物理页与 64 B Cache Line 的三层尺度分工，说明分页为何不破坏空间局部性。
tags: [Virtual Memory, Cache Line, Stack Frame, ECE 320]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx9qxlk83280
sourceThread: mx57abouuvo6
sourceSelection: "一个函数的栈帧在物理内存中大多也是连续的，只在跨 4 KB 页边界时才可能断开：操作系统按 Page（内存页，通常 4 KB = 4096 字节） 分配物理内存——页与页之间在物理 DRAM 里可能分散在各处，但同一个 4 KB 页内部在物理上严格连续。普通函数的栈帧往往只有几十到几百字节，完全塞得进同一页，所以物理上也是连续的；只有恰好跨过 4 KB 页边界时，前后两半才可能落在不同的物理页里。\n这完全不违反 Spatial Locality（空间局部性）：因为硬件吃局部性的粒度远小于 4 KB——一条 Cache Line（缓存行） 只有 64 字节，一个 4 KB 物理页里整整有 64 条连续的 Cache Line！只要在同一页内读写相邻变量，硬件照样整条 64 字节拉进 L1 SRAM Cache，空间局部性稳稳生效。"
createdAt: "2026-12-05T01:43:07.609Z"
updatedAt: "2026-12-05T01:43:07.609Z"
---

## 核心定位

解决「软件需要连续地址、OS 需要灵活分配 DRAM、硬件需要吃满 Spatial Locality（空间局部性）」三者的底层兼容问题。本质是**三层尺度逐级解耦**：**Virtual Address（虚拟地址）** 保证软件视图连续，**Page（内存页，4 KB）** 实现物理按块分配，**Cache Line（缓存行，64 B）** 承载硬件局部性加速。

## 结构骨架

- **Stage 1：函数入口开辟 Stack Frame（栈帧）**
  - 进门先执行 `addi sp, sp, -N` 挪出整块栈帧空间，再将 `fp` 钉在高地址起点。
  - 运行期间满足 $fp - sp = N$（初始即有空间，$sp \neq fp$）。
- **Stage 2：ALU 计算 Virtual Address（虚拟地址）**
  - CPU 寄存器（`pc`、`sp`、`fp`）与 ALU 偏移计算（如 `fp - 12 = 0x0FF4`）产生的**全是虚拟地址**。
- **Stage 3：MMU / TLB 地址翻译**
  - 虚拟地址送入硬件 **MMU（内存管理单元）** 中的 **TLB（Translation Lookaside Buffer，地址转换旁路缓冲）**，瞬间翻译为 **Physical Address（物理地址）**，再访问 Cache 或 DRAM。
- **Stage 4：Page（物理页）与 Cache Line（缓存行）承载数据**
  - OS 按 $4\text{ KB} = 4096\text{ B}$ 分配物理页：**页内物理严格连续**，页与页之间可分散在 DRAM 各处。
  - 硬件按 $64\text{ B}$ Cache Line 拉入 L1 SRAM Cache，单个 $4\text{ KB}$ 物理页内包含 $4096 / 64 = 64$ 条连续 Cache Line。

## 关键权衡（Tradeoffs）

| 层次 | 粒度 | 核心职责 | 连续性特征 |
| :--- | :--- | :--- | :--- |
| Virtual Address（虚拟地址） | 字节级（整段栈区） | 软件视图永远连续，方便基址+偏移寻址 | 逻辑上全程连续 |
| Physical Page（物理内存页） | $4\text{ KB}$ ($4096\text{ B}$) | OS 按块灵活分配 DRAM，避免整段搬移 | **页内严格连续**，仅跨页边界时可能断开 |
| Cache Line（缓存行） | $64\text{ B}$ | 硬件批量预取，吃满 Spatial Locality | 远小于页尺度（单页 64 条），页内稳享局部性 |

## 避坑与边界

- **误把 `fp - 12` 当物理地址**：在带 OS 的现代计算机中，CPU 寄存器存的和 ALU 算的都是虚拟地址，必须经 MMU/TLB 翻译后才对应物理地址。
- **误以为分页会让单个栈帧在物理上支离破碎**：普通函数栈帧通常只有几十到几百字节，大多完整塞进同一个 $4\text{ KB}$ 页内，物理上也是连续的；**仅在恰好跨过 $4\text{ KB}$ 页边界时**，前后两半才可能落在不同物理页。
- **误以为分页破坏 Spatial Locality（空间局部性）**：Cache Line 仅 $64\text{ B}$，比 $4\text{ KB}$ 物理页小 64 倍；只要相邻局部变量位于同一页内，硬件照样整条 $64\text{ B}$ 拉进 L1 SRAM Cache，局部性不受影响。

## 10 秒自测

1. ALU 执行 `fp - 12` 得到的 `0x0FF4` 是虚拟地址还是物理地址？它靠什么硬件变成物理地址？
2. 物理内存按 $4\text{ KB}$ 分页导致页间可能不连续，为什么函数读写相邻栈变量依然能吃满 Spatial Locality？

<details><summary>点击核对要点</summary>

1. 是 **Virtual Address（虚拟地址）**；送入 **MMU** 中的 **TLB（Translation Lookaside Buffer）** 翻译为 **Physical Address（物理地址）**。
2. 同一 $4\text{ KB}$ 物理页内部严格连续，且硬件利用局部性的粒度是 **$64\text{ B}$ Cache Line**（1 页内含 64 条连续 Cache Line），普通栈帧大多落在同一页内，L1 Cache 照常整条拉取相邻数据。

</details>
