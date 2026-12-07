---
id: nmx2j0ix9zl0t
title: SRAM 时序逻辑与 6T/DFF 实现
summary: SRAM 靠正反馈环路锁存状态，属时序逻辑；结合阵列选通与 6T/8T/DFF 变体，支撑高速寄存器堆存储。
tags: [SRAM, Sequential Logic, Register File]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx2iyd6cn80r
sourceThread: mx2ivdy9x6c8
createdAt: "2026-11-30T00:24:56.781Z"
updatedAt: "2026-11-30T00:24:56.781Z"
---

## 核心定位
- **本质**：SRAM 属于 **Sequential Logic（时序逻辑）**——靠内部电路正反馈把 `0`/`1` 锁死，输出依赖历史状态，而不只取决于当前输入。
- **解决的瓶颈**：在 CPU 内部提供高密度、低延迟的并行读写存储（如 **Register File（寄存器堆）**）。

## 结构骨架
- **宏观组织 -> SRAM Array（二维阵列）**
  - 以 32×32 寄存器堆为例：排成 **32 行 × 32 列** 格子表。
  - **Wordline（字线，行线）**：选中目标行（即哪一个寄存器）。
  - **Bitline（位线，列线）**：32 条列线一口气并行读出或写入整行 32 bit。
- **微观单元 -> 6T SRAM Cell（六管静态存储单元，存 1 bit）**
  - **存储核心（4T）**：两个首尾相连的 **Cross-coupled Inverters（交叉耦合反相器）** 形成正反馈记忆环，不断电即保持状态。
  - **读写开关（2T）**：左右各 1 个 **Access Transistors（访问管）**，栅极连 **Wordline**，另一端连一对互补 **Bitline**；字线变高时导通读写。
- **同源电路 -> Latch 与 Register 的门控差异**
  - 记忆核心同为 **Cross-coupled Inverters**，区别在于前面的 **Transmission Gate（传输门开关）** 数量与级联方式：
  - **D-Latch（锁存器）**：仅 1 道传输门开关。
  - **Register / D Flip-Flop（触发器）**：将两个锁存器**反相串联**。

## 关键权衡（Tradeoffs）
多端口 **Register File**（如 2R1W、超标量 8R4W）的常见实现对比：

| 方案 | 核心结构 | 优势 | 局限 / 适用场景 |
| :--- | :--- | :--- | :--- |
| **6T SRAM** | 4T 反相器环 + 2T 访问管 | 面积小、存储密度高 | 读写共用路径，多端口并发易互相干扰 |
| **8T SRAM** | 在 6T 基础上**分离读/写端口** | 避免同时读写互相干扰 | 面积大于 6T，常用于多端口寄存器堆 |
| **D Flip-Flop 阵列** | 双锁存器反相串联 | 端口扩展直接、抗干扰强 | 晶体管开销最大，适合端口极多或小容量场景 |

## 避坑与边界
- **误区：把 SRAM 当成 Combinational Logic（组合逻辑）**：不要被「给地址就出数据」迷惑；只要内部靠正反馈环路保持历史状态，就属于 **Sequential Logic（时序逻辑）**。
- **误区：混淆 Latch 与 Register 的电路本质**：二者底层记忆环完全相同（都是交叉耦合反相器），真正区分它们的是「单道传输门」还是「两级锁存器反相串联」。
- **多端口边界**：标准 6T SRAM 在多端口并发读写时易互相干扰，工程上常改用 **8T SRAM**（读写端口分离）或直接用 **D Flip-Flop** 阵列拼接。

## 10 秒自测
1. 为什么说 SRAM 是时序逻辑，而不是组合逻辑？
<details><summary>点击核对要点</summary>因为单元内部用 <b>Cross-coupled Inverters（交叉耦合反相器）</b> 构成正反馈环路记住 <code>0</code> 或 <code>1</code>，输出依赖之前存下的状态，而不只由当前输入决定。</details>

2. 6T SRAM Cell 的 6 个管子如何分工？为什么多端口 Register File 常改用 8T？
<details><summary>点击核对要点</summary>中间 4 个管子组成交叉耦合反相器锁存 1 bit，左右 2 个是受 <b>Wordline（字线）</b> 控制的访问管，连接互补 <b>Bitline（位线）</b>。多端口同时读写时 6T 易互相干扰，8T 通过<b>把读端口和写端口分开</b>解决该问题。</details>
