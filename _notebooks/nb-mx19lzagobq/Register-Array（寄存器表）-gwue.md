---
id: nmxcydj30gwue
title: Register Array（寄存器表）
summary: 用 Flip-Flops 搭小型多行表，支持全行并行输出与 CAM 单拍匹配，专用于 MSHR、TLB。
tags: [Register Array, CAM, 6T SRAM, MSHR]
sourceTopic: mx0yus8ao10
sourceTitle: "Unit 0-3: Course Overview & RISC-V Overview"
sourceQa: mxcy7usyfov9
sourceThread: mxb82y1qqczf
sourceSelection: 寄存器表（Register Array）：就是用标准触发器（Flip-Flops）拼出的一张小型多行表格（比如 16 行，每行存 Valid、Block Addr、子表等），不像大容量的 6T SRAM 一次只能按行号读出一行，触发器阵列可以把所有行同时拉出来给组合逻辑看。
createdAt: "2026-12-07T07:32:39.516Z"
updatedAt: "2026-12-07T07:32:39.516Z"
---

## 核心定位
- **解决瓶颈**：大容量 6T SRAM 受限于字线/位线译码，每拍只能按行号（Index）读出 1 行，无法满足 **MSHR、TLB** 等微架构部件「1 拍内并行检查所有条目」的需求。
- **硬件本质**：用标准 **Flip-Flops（触发器）** 拼接成的小型多行表格（如 16 行），可将所有行的输出端同时拉出给组合逻辑，是实现 **CAM（Content-Addressable Memory，内容寻址存储器）** 的物理底座。

## 结构骨架
- **存储阵列层（Register Array）**：
  - 由 $N$ 行（典型如 8～32 行）D-FF 组成，每行存放结构化字段（如 MSHR 中的 `Valid`、`Block Addr`、子表等）。
  - **全行并发读出**：无需按地址译码选行，所有行的数据同时暴露给下游组合逻辑。
- **并行匹配层（CAM 组合逻辑）**：
  - **寻址反转**：普通 RAM 是「给门牌号查内容」；**CAM** 是「给内容（如块地址 `0x1000`）查门牌号」。
  - **单拍并行比对**：把目标地址同时广播给全部 $N$ 行，每行旁硬连线焊有 `==` 比较器（**XNOR 门阵列**），在 **1 拍内**并行比完，命中行的匹配线直接拉高。

## 关键权衡（Tradeoffs）

| 维度 | Register Array + CAM（触发器阵列） | 6T SRAM（静态随机存储器） |
| :--- | :--- | :--- |
| **访问方式** | 全行并行输出 / 按内容单拍并行匹配 | 按行号译码，每次仅读/写 1 行 |
| **面积与功耗** | **大且费电**（D-FF 面积大 + 每行焊比较器） | **高密度省电**（仅 6 晶体管/bit，共享读写电路） |
| **典型规模** | 小型表（数行～数十行） | 大容量（KB～MB 级） |
| **适用场景** | **MSHR**、**TLB** 等小而快的全相联结构 | L1/L2/L3 Cache 主存储阵列 |

## 避坑与边界
- **Register Array ≠ CAM**：Register Array 指的是「用触发器拼出、能把所有行同时拉出来看」的存储载体；只有给每行再配上并行比较器实现「给内容查行号」时，才构成完整的 **CAM**。
- **不可替代大容量 Cache**：触发器阵列加上全行比较器面积大、动态功耗高，条目数一多就会导致面积与功耗爆炸，因此只用在 MSHR、TLB 这类小表里。

## 10 秒自测
1. **为什么 MSHR 要用 Register Array + CAM，而不是更省面积的 6T SRAM？**
   <details><summary>点击核对要点</summary>新 Miss 到达时，必须在 1 拍内检查该 Block Address 是否已有在途请求（以便 Coalescing 合并）；6T SRAM 一次只能按行号读 1 行，而 Register Array 可将全部行同时拉给 XNOR 比较器完成单拍并行匹配。</details>
2. **普通 RAM 和 CAM 的查找方向有什么本质区别？**
   <details><summary>点击核对要点</summary>RAM 是「给门牌号（索引）→ 吐出该行内容」；CAM 是「给内容（如 0x1000）→ 全表并行比对，直接拉高对应行的命中线」。</details>
