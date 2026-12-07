---
id: nmx9qzjlff23x
title: 虚拟地址转换（MMU/TLB 与访存尺度）
summary: 解析 CPU 虚拟地址经 MMU/TLB 转为物理地址的链路，以及 4 KB 页与 64 B 缓存行如何协同保障空间局部性。
tags: [Virtual Memory, MMU/TLB, Cache, Stack Frame]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx9qxlk83280
sourceThread: mx57abouuvo6
sourceSelection: 0x0FF4 是 Virtual Address（虚拟地址），不是物理地址：在现代有操作系统的电脑上，CPU 寄存器（pc、sp、fp）和 ALU 算出来的全是虚拟地址。紧接着它会被送进硬件 MMU（内存管理单元） 里的 TLB（Translation Lookaside Buffer，地址转换旁路缓冲），瞬间翻译成真正的 Physical Address（物理地址），再去访问 Cache 或 DRAM。
createdAt: "2026-12-05T01:42:31.155Z"
updatedAt: "2026-12-05T01:42:31.155Z"
---

## 核心定位
解决「软件需要连续地址空间」与「物理 DRAM 离散分配、硬件高效缓存」之间的矛盾。现代有操作系统的 CPU 全程使用 **Virtual Address（虚拟地址）** 运算，经硬件 **MMU / TLB** 翻译为 **Physical Address（物理地址）**，再按 **4 KB Page** 与 **64 B Cache Line** 分层访存。

## 结构骨架

- **Stage 1：CPU 算址（全程虚拟地址）**
  - `pc`、`sp`、`fp` 等寄存器与 ALU 算出的地址全部是 **Virtual Address（虚拟地址）**。
  - 函数入口通常先预留整块栈帧（如 `addi sp, sp, -N`），再将 `fp` 锚定在栈帧高地址起点，运行期间满足 `fp - sp = N`（**Stack Frame，栈帧** 大小）；例如 `fp (0x1000) - 12 = 0x0FF4` 仍是虚拟地址。
- **Stage 2：硬件翻译（MMU + TLB）**
  - 虚拟地址送入 **MMU（Memory Management Unit，内存管理单元）** 内的 **TLB（Translation Lookaside Buffer，地址转换旁路缓冲）**，瞬间翻译成真正的 **Physical Address（物理地址）**。
- **Stage 3：物理访存（Page 与 Cache Line 分层）**
  - OS 按 **Page（内存页，通常 4 KB = 4096 B）** 分配物理内存：页间可在 DRAM 中分散，但**同一页内部物理严格连续**。
  - 硬件按 **Cache Line（缓存行，通常 64 B）** 加载数据到 L1 SRAM Cache：单个 4 KB 物理页包含 $4096 / 64 = 64$ 条连续 Cache Line。

## 关键权衡（Tradeoffs）

| 层级 / 机制 | 典型粒度 | 核心职责 | 工程权衡 |
| :--- | :--- | :--- | :--- |
| **Virtual Address（虚拟地址）** | 进程连续视图 | 软件看起来永远连续 | 简化编译与栈寻址，但引入地址翻译开销（靠 TLB 隐藏） |
| **Physical Page（物理页）** | 4 KB（4096 B） | OS 按块灵活分配物理内存 | 避免大块连续内存分配难题，但跨页时物理地址可能断开 |
| **Cache Line（缓存行）** | 64 B | 硬件吃满空间局部性 | 尺度远小于页（$1/64$），相邻变量同属一行，高效预取 |

## 避坑与边界

- **误区 1：把 ALU 算出的 `fp - offset` 当成物理地址**
  - 现代有 OS 的电脑上，寄存器和 ALU 接触的全是虚拟地址；物理地址在 MMU/TLB 翻译后才产生，用于访问 Cache 或 DRAM。
- **误区 2：认为栈帧在物理上处处不连续，会破坏空间局部性**
  - 普通函数栈帧仅几十到几百字节，绝大多数完整落在同一个 4 KB 物理页内（物理连续），仅在恰好跨 4 KB 页边界时前后两半才可能断开。且单页内有 64 条连续的 64 B Cache Line，完全不违反 **Spatial Locality（空间局部性）**。
- **误区 3：以为函数分配栈空间时初始 `sp == fp`**
  - 绝大多数函数进门先执行 `addi sp, sp, -N` 挪出整个栈帧，再把 `fp` 钉在高地址起点，运行期间 `fp - sp = N`。

## 10 秒自测

1. 物理内存按 4 KB 页离散分配，为什么访问栈上相邻变量依然能享受 Spatial Locality（空间局部性）？
<details><summary>点击核对要点</summary>硬件利用局部性的粒度是 64 B 的 Cache Line，远小于 4 KB 物理页。同一物理页内严格连续，包含 64 条连续 Cache Line，普通栈帧大多完全落在同一页内，硬件照常整行拉入 L1 Cache。</details>

2. CPU 用 `fp - 12` 算出 `0x0FF4` 后，在访问 Cache/DRAM 前必须经过什么硬件路径？
<details><summary>点击核对要点</summary>0x0FF4 是 Virtual Address（虚拟地址），必须送入 MMU（内存管理单元）里的 TLB（地址转换旁路缓冲），翻译成 Physical Address（物理地址）后再访问 Cache 或 DRAM。</details>
