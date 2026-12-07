---
id: nmxckg1m5mtj2
title: RVC 与 Cache Line 跨边界取指
summary: 引入 16 位 RVC 放弃 4 字节对齐后，32 位指令可能跨 Cache Line 边界，需硬件拼接半截指令。
tags: [RISC-V, RVC, Cache Line, 指令对齐]
sourceTopic: mx0yus8ao10
sourceTitle: "Unit 0-3: Course Overview & RISC-V Overview"
sourceQa: mxck1gktov3a
sourceThread: mxb82y1qqczf
sourceSelection: "如果一个 CPU 只支持纯 32 位指令（没有 16 位 RVC），那每条指令的起始地址一定是 4 的倍数（0, 4, …, 60, 64），永远不可能跨过 64 字节的 Cache Line 边界；正是为了引入 16 位 RVC 节省代码体积，放弃了 4 字节对齐，硬件才不得不付出「处理跨边界半截指令」的代价。"
createdAt: "2026-12-07T01:02:42.221Z"
updatedAt: "2026-12-07T01:02:42.221Z"
---

## 核心定位
引入 **RVC（RISC-V Compressed Instructions，16 位压缩指令）** 后，指令放弃了严格的 4 字节 **Natural Alignment（自然对齐）**，改为 2 字节对齐；这虽然节省了代码体积，但导致 32 位指令可能横跨 **Cache Line（缓存行）** 或 **Fetch Block（取指块）** 边界，硬件不得不付出处理「跨边界半截指令」的代价。

## 结构骨架
- **Cache Line / Cache Block（缓存行 / 缓存块）**
  - 内存按固定大小（现代 CPU 多为 **64B**）切分为固定区间：`0~63`、`64~127`……
  - 缺数据时整箱搬入缓存，核心动机是利用 **Spatial Locality（空间局部性）**。
- **Fetch Block（取指块）**
  - 前端每次从 L1 缓存捞入 **Fetch Buffer（取指缓冲区）** 的固定块（如 **16B**），相当于把 64B Cache Line 分 4 次端出，边界同样按固定倍数切齐。
- **跨边界触发条件（被劈成两半）**
  - 纯 32 位指令：起始地址必为 $4$ 的倍数（$0, 4, \dots, 60, 64$），因 $4 \mid 64$，**永远不会**跨过 64B 边界。
  - 支持 RVC 混排：指令按 $2$ 字节紧密排布（任意偶数地址）。若前面指令占满 `0~61`，地址 `62` 处来了一条 32 位（4B）指令（占 `62~65`），就会横跨 `63 | 64` 边界：
    - 低半截 `H0`（`62~63`）留在第 0 个 Cache Line 末尾
    - 高半截 `H1`（`64~65`）掉进第 1 个 Cache Line 开头

## 关键权衡（Tradeoffs）

| 维度 | 纯 32 位定长指令 | 32 位 + 16 位 RVC 混排 |
| :--- | :--- | :--- |
| **对齐方式** | 4 字节 **Natural Alignment** | 2 字节对齐（任意偶数地址） |
| **代码体积** | 较大 | 更紧凑（节省代码空间） |
| **跨边界问题** | **无**（永不跨 16B / 64B 边界） | **有**（32 位指令可能被边界劈成两半） |
| **取指硬件代价** | 简单，单次取指即得完整指令 | 需额外处理跨边界半截指令的缓存与拼接 |

## 避坑与边界
- **Cache Block 就是 Cache Line**：两者是完全同一个概念——教材常叫 Cache Block（缓存块），工程界常叫 Cache Line（缓存行），不要误认为是不同结构。
- **区分 Cache Line 与 Fetch Block**：两者都按固定倍数硬切边界，但粒度不同（如 Cache Line 为 64B，Fetch Block 为 16B）；支持 RVC 后，32 位指令在 16B Fetch Block 边界（如 `14~17`）同样会被劈成两半。
- **谁会被劈开**：16 位 RVC 本身只占 2B 且 2B 对齐，不会跨边界；被劈开的始终是落在 $4k+2$ 偶数地址上的 32 位（4B）指令。

## 10 秒自测
1. 为什么纯 32 位 CPU 永远不会遇到「指令跨 64B Cache Line 边界」的问题？
<details><summary>点击核对要点</summary>因为纯 32 位指令满足 4 字节 Natural Alignment，起始地址恒为 4 的倍数（0, 4, ..., 60, 64），64 能被 4 整除，任何 4B 指令都不会横跨 63 | 64 边界。</details>

2. 引入 16 位 RVC 后，什么情况下指令会被 Cache Line 边界劈成两半？
<details><summary>点击核对要点</summary>当一条 32 位（4B）指令的起始地址恰好落在 Cache Line 末尾最后 2 字节（如地址 62，占用 62~65）时，低半截 H0 留在第 0 个 Cache Line（0~63），高半截 H1 掉进第 1 个 Cache Line（64~127）。</details>
