---
id: nmx4fao9f15d8
title: 存储阵列并行：加真端口 vs Split/Banking
summary: 小阵列（如寄存器堆）用真多端口换并行，大阵列（如 L1 Cache、DRAM）靠 Split/Banking 低成本换高并发。
tags: [SRAM, Cache, Banking, Microarchitecture]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx4drlssmu62
sourceThread: mx3xo80exa51
createdAt: "2026-12-01T08:16:24.147Z"
updatedAt: "2026-12-01T08:16:24.147Z"
---

## 核心定位

解决流水线同拍多路访存（取指 + 读写数据、超标量多条 `load` 并发）带来的端口争抢瓶颈。芯片设计通用心法：**小阵列靠 True Multi-Port（加真端口）换并行，大阵列绝不硬加真端口，而是靠 Split / Banking（拆分分体）换并行**。

## 结构骨架

- **小阵列（Register File，~128B）→ True Multi-Port（真多端口，如 `2R1W`）**
  - 单元结构：从标准 `6T SRAM` 扩充至 `8T / 10T`，并增加多套走线。
  - 机制特点：总容量极小（如 32 个寄存器），晶体管与面积膨胀几乎无感，换来**确定性、零冲突**的同拍多读写。
- **大阵列粗拆分（L1 Cache，~64KB）→ Split Cache（I-Cache + D-Cache）**
  - 单元结构：将 64KB 劈成两块 32KB 的廉价 `6T` 单端口 SRAM。
  - 机制特点：几乎不增额外晶体管即免费拿到「取指 + 数据读写」双通道；两块缓存各自瘦身，且物理上能分别贴近流水线前端与后端。
- **大阵列细拆分（L1 D-Cache 内部 / DRAM）→ Multi-Banked（多体分块）**
  - 场景驱动：Superscalar（超标量）核心每拍需同时发射 2–3 条 `load`。
  - 机制特点：将 32KB L1 D-Cache 按地址低位交错切成 8 或 16 个更小的单端口 SRAM Bank；同拍访问落在不同 Bank 即零冲突并行，仅撞入同 Bank 时触发 **Bank Conflict（存储体冲突）**（其中一条多等 1 拍）。

## 关键权衡（Tradeoffs）

| 维度 | True Multi-Port（真多端口） | Split / Multi-Banked（拆分 / 多体） |
| :--- | :--- | :--- |
| **适用规模** | 小阵列（~128B 寄存器堆） | 大阵列（64KB Cache、GB 级 DRAM） |
| **面积与单元开销** | 高（`6T` → `8T/10T` + 多套走线，大阵列面积近乎翻倍） | 低（保留廉价 `6T` 单端口单元） |
| **延迟与功耗** | 大阵列位线变长，延迟变慢、功耗飙升 | 阵列瘦身、走线更短，延迟与功耗更优 |
| **并发保障** | 100% 无冲突 | 绝大多数周期零冲突，偶发 Bank Conflict / 双 Miss 排队 |

## 避坑与边界

1. **以为把 L1 拆成 I/D-Cache 就彻底消除了争抢**：如果同一拍发生 **I-Miss + D-Miss**，两路请求确实会在统一的 L2 门口争抢排队。但硬件遵循 **Make the Common Case Fast（加速常见情况）**——L1 命中率常在 **90%–99%**，拆分先保住绝大部分周期的满速并行；不到 1% 的双 Miss 本来去 L2/DRAM 就要等十几到几百拍，多排一两拍无伤大雅。
2. **试图把 Register File 的 `2R1W` 直接搬到统一 L1**：两者规模差了约 **500 倍**（128B vs 64KB），小阵列能承受的端口膨胀放在大阵列上会引发面积、位线延迟与功耗的全面恶化。
3. **混淆 Split 与 Banking 的边界**：Split（I/D 分离）解决「取指 vs 数据」两类访问的冲突；Multi-Banked 解决同类访存（如多条 `load`）的内部并发，但仍存在偶发 **Bank Conflict** 需多等 1 拍。

## 10 秒自测

1. 为什么 128B 寄存器堆敢做 `2R1W` 真多端口，而 64KB L1 Cache 宁可拆成两块 32KB 单端口？
<details><summary>点击核对要点</summary>规模相差约 500 倍。大阵列硬加真端口会让单元从 6T 膨胀到 8T/10T 并增加多套走线，导致面积几乎翻倍、位线变长拖慢延迟且功耗飙升；拆成两块 32KB 廉价 6T 单端口几乎不增晶体管就能换来双端口，还能贴近流水线前后端。</details>

2. 既然同拍发生 I-Miss 和 D-Miss 仍会在统一 L2 争抢，把 L1 拆开的工程意义何在？
<details><summary>点击核对要点</summary>遵循 Make the Common Case Fast（加速常见情况）：L1 命中率高达 90%–99%，拆分保证了 90%+ 周期里的零冲突满速并行；罕见的双 Miss 本身访问 L2/DRAM 延迟就达十几到几百拍，多排队 1–2 拍几乎没有影响。</details>
