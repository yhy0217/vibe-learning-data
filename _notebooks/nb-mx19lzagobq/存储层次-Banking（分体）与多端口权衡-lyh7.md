---
id: nmx4x9t95lyh7
title: 存储层次 Banking（分体）与多端口权衡
summary: 用 Banking（分体并发）替代真多端口，在控制面积功耗的前提下提供并发带宽并隐藏延迟。
tags: [ECE 320, Memory Hierarchy, Banking, Cache, DRAM]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx4vwt9th5f4
sourceThread: mx3xo80exa51
sourceSelection: 为什么只有 Register File（寄存器堆） 敢直接做「真多端口」（一拍能同时读 6~10 个寄存器）而不靠 Banking？因为寄存器堆总共才几百字节，多加晶体管也占不了多少面积；一旦到了几十 KB 的 L1D 乃至几十 GB 的 DRAM，真多端口的面积和功耗代价直接爆炸，Banking（分体并发） 就成了全存储层次唯一划算的通用解法。
createdAt: "2026-12-01T16:39:37.049Z"
updatedAt: "2026-12-01T16:39:37.049Z"
---

## 核心定位
在几十 KB 到几十 GB 的大容量存储中，直接堆砌 **True Multi-Porting（真多端口）** 会导致面积与功耗爆炸。**Banking（物理分体并发）** 将存储阵列切分为多个独立 Bank，用接近单端口的硬件代价，成为从 L1D 到 DRAM 唯一划算的通用并发解法。

## 结构骨架
- **Register File（寄存器堆，数百 B）**：容量极小，直接做 **True Multi-Porting（真多端口）**（单拍同时读 6~10 个寄存器），无需依赖 Banking。
- **L1 Cache（几十 KB）**：
  - **Split（指令/数据分离）**：拆成 **L1I** 与 **L1D**，满足 CPU 每拍同时取指与读写数据。
  - **Banking（分体）**：L1D 内部按 Bank 切分，低代价支持多路并发访存。
- **L2 / L3 Cache（几百 KB ~ 几十 MB）**：
  - 通常为 **Unified（指令与数据统一存放）**，同样采用 **Banking**。
  - 多核芯片上的 **L3** 常按核心划分为多个分布式 **L3 Slice（切片）**。
- **DRAM（几十 GB）**：
  - 1T1C 单元极度追求密度，无法做多端口或整块复制。
  - 芯片内部分成 8~32 个独立 Bank，借助 **Bank-Level Parallelism（体级并行）**：当 Bank 0 耗时几十 ns 关旧行/开新行时，内存控制器立刻读写已开好行的 Bank 1，把等待时间**隐藏（Hide）**掉。

## 关键权衡（Tradeoffs）
| 机制 | 典型层级 | 面积/功耗代价 | 解决的核心痛点 |
| :--- | :--- | :--- | :--- |
| **True Multi-Porting（真多端口）** | Register File | 极高（仅百字节级可承受） | 单拍无冲突多路读写 |
| **Split（I/D 分离）** | L1（L1I + L1D） | 中（独立两套阵列与通路） | 取指与数据访存同拍解耦 |
| **Banking（物理分体）** | L1D / L2 / L3 / DRAM | 低（接近单端口单元开销） | 大容量下的并发吞吐与延迟隐藏 |

## 避坑与边界
- **误区 1：DRAM 做 Banking 是因为「可以接受延迟」** -> 恰恰相反，DRAM 分 Bank 的核心目的正是**隐藏（Hide）**单 Bank 换物理行带来的几十 ns 慢延迟，而不是妥协接受延迟。
- **误区 2：记反 L1 与 L2/L3 的 Split 和 Banking** -> **Split（I/D 分离）** 是 **L1** 才做的；**L2 和 L3** 通常是 **Unified（统一）**（多核 L3 切分的是 **L3 Slice**，而非按指令/数据拆分）；而 **Banking** 是 **L1D、L2、L3、DRAM 全都会做**，只是每层解决的痛点不同。

## 10 秒自测
1. 为什么只有 Register File 敢做真多端口，而 L1D 到 DRAM 都靠 Banking？
<details><summary>点击核对要点</summary>Register File 总容量仅几百字节，加多端口晶体管面积和功耗可控；L1D（几十 KB）到 DRAM（几十 GB）容量大几个数量级，真多端口代价直接爆炸，Banking 是唯一划算的通用方案。</details>

2. L1、L2、L3 中谁做 Split、谁做 Banking？DRAM 做 Banking 是为了容忍延迟吗？
<details><summary>点击核对要点</summary>只有 L1 做 Split（L1I/L1D），L2/L3 通常是 Unified（多核 L3 分 L3 Slice）；L1D、L2、L3、DRAM 全都做 Banking。DRAM 做 Banking 不是为了接受延迟，而是用 Bank-Level Parallelism 在某 Bank 换行时并发访问其他已开行的 Bank，从而隐藏慢延迟。</details>
