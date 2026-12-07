---
id: nmx9r9v0w5ick
title: 虚拟页（Page）映射与空间局部性
summary: 拆解虚拟地址按 4 KB Page 映射到物理内存的链路，说明页间离散为何不破坏 Cache 空间局部性。
tags: [Virtual Memory, Page, MMU/TLB, Spatial Locality]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx9qxlk83280
sourceThread: mx57abouuvo6
sourceSelection: 操作系统按 Page（内存页，通常 4 KB = 4096 字节） 分配物理内存——页与页之间在物理 DRAM 里可能分散在各处，但同一个 4 KB 页内部在物理上严格连续
createdAt: "2026-12-05T01:50:32.528Z"
updatedAt: "2026-12-05T01:50:32.528Z"
---

## 核心定位
现代操作系统以 **Page（内存页，通常 4 KB）** 为单位执行 **Virtual Address（虚拟地址）→ Physical Address（物理地址）** 映射：对外给软件提供“连续地址空间”抽象，对内允许物理 DRAM 按页离散分配，同时靠**页内物理严格连续**保证硬件 **Spatial Locality（空间局部性）** 照常生效。

## 结构骨架
- **地址生成（CPU Core）**：`pc`、`sp`、`fp` 等寄存器保存的值及 ALU 算出的偏移地址（如 `fp - 12`）**全是 Virtual Address（虚拟地址）**。
- **地址翻译（MMU + TLB）**：虚拟地址送入 **MMU（内存管理单元）**，由其中的 **TLB（Translation Lookaside Buffer，地址转换旁路缓冲）** 瞬间翻译为 **Physical Address（物理地址）**，再访问 Cache 或 DRAM。
- **三层尺度分工（软件 → OS → 硬件）**：
  - **Virtual Address Space（虚拟地址空间）**：保证软件视角永远连续（如函数栈帧 `fp - sp = N`）。
  - **4 KB Physical Page（物理页，4096 B）**：OS 分配物理内存的最小粒度；**页间可离散，页内物理严格连续**。
  - **64 B Cache Line（缓存行）**：硬件搬运与吃局部性的粒度；1 个 4 KB 物理页 = $4096 / 64 = 64$ 条连续 Cache Line。

## 关键权衡（Tradeoffs）
| 维度 | 物理整体连续分配 | 按 4 KB Page 分页映射（主流） |
| :--- | :--- | :--- |
| **内存分配灵活性** | 低，大块连续空间难找 | 高，物理 DRAM 可按页灵活分散分配 |
| **硬件翻译开销** | 无额外翻译步骤 | 需 **MMU / TLB** 实时完成虚实地址转换 |
| **空间局部性** | 全局物理连续 | 页内 64 条 Cache Line 连续，局部性几乎无损 |

## 避坑与边界
- **误区 1：把 `fp - 12` 算出的栈地址当成物理地址**
  在带操作系统的现代 CPU 上，寄存器与 ALU 产出的都是虚拟地址，必须经 MMU/TLB 翻译后才能定位真正的物理内存。
- **误区 2：以为函数栈帧在物理内存里处处断开**
  函数进门先执行 `addi sp, sp, -N` 划出整个 **Stack Frame（栈帧）**（常见仅几十到几百字节），绝大多数时候完整落在**同一 4 KB 页内**，物理上完全连续；只有恰好跨过 4 KB 页边界时，前后两半才可能分散在不同物理页。
- **误区 3：以为分页离散会破坏 Spatial Locality（空间局部性）**
  不冲突。Page（4 KB）与 Cache Line（64 B）尺度相差 64 倍，同一页内读写相邻变量仍会整条 64 B 拉入 L1 SRAM Cache。

## 10 秒自测
1. 一个函数的 Stack Frame 在物理 DRAM 中一定连续吗？如果不一定，为什么不会破坏空间局部性？
<details><summary>点击核对要点</summary>不一定——仅当栈帧恰好跨越 4 KB Page 边界时，前后两半才可能落在离散物理页；但同一 4 KB 页内部物理严格连续，足足包含 64 条 64 B Cache Line，硬件仍能整行加载进 L1 Cache，空间局部性照常生效。</details>

2. CPU 通过 `fp` 减去偏移量得到局部变量地址后，接下来靠什么硬件把它转换成物理地址？
<details><summary>点击核对要点</summary><b>MMU（内存管理单元）</b> 及其内部的 <b>TLB（Translation Lookaside Buffer，地址转换旁路缓冲）</b>，翻译得到 Physical Address 后再访问 Cache 或 DRAM。</details>
