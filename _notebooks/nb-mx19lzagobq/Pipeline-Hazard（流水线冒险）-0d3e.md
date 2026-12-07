---
id: nmxcys4sf0d3e
title: Pipeline Hazard（流水线冒险）
summary: 按卡住根源将流水线冒险分为结构、数据、控制三类，明确 MSHR 全满归属结构冒险及各类经典解法。
tags: [Pipeline, Hazard, Structural Hazard, MSHR]
sourceTopic: mx0yus8ao10
sourceTitle: "Unit 0-3: Course Overview & RISC-V Overview"
sourceQa: mxcypvjc2ps3
sourceThread: mxb82y1qqczf
sourceSelection: "1. 什么是 Hazard？为什么 MSHR 全满属于 Structural Hazard？\n**Hazard（流水线冒险）**的本质只有一句话：在流水线里，下一条指令本该在下一拍往前挪一格，却因为某种障碍挪不动了。\n按「卡住的原因是谁」，流水线冒险严格分成三大类，MSHR 全满因为是「物理槽位不够用」，所以属于第一类 Structural Hazard（结构冒险）：\nStructural Hazard（结构冒险）Data Hazard（数据冒险）Control Hazard（控制冒险）一句话本质硬件资源不够用，撞车了后条指令要等前条指令算出的原料分支/跳转还没算完，走错路口了典型例子MSHR 槽位全满、单端口内存被 IF 和 MEM 同时抢、除法器正忙Load-Use（先 Load 再紧接着 Add 用它的结果）beq / jalr 条件未定，后面已提前取指经典解法加硬件（加端口/加 MSHR 槽位），满时只能 StallForwarding（前递绕过写回），绕不过则 StallBranch Prediction（分支预测），猜错就 FlushStructural Hazard（结构冒险）一句话本质硬件资源不够用，撞车了典型例子MSHR 槽位全满、单端口内存被 IF 和 MEM 同时抢、除法器正忙经典解法加硬件（加端口/加 MSHR 槽位），满时只能 StallData Haza"
createdAt: "2026-12-07T07:44:00.831Z"
updatedAt: "2026-12-07T07:44:00.831Z"
---

## 核心定位

**Pipeline Hazard（流水线冒险）**的本质是：下一条指令本应在下一拍往前挪一格，却因某种障碍挪不动了。按**卡住的根源**严格拆分为三类，用于快速定位停顿原因并匹配硬件解法。

## 结构骨架

- **Structural Hazard（结构冒险）** -> **硬件资源不够用，物理撞车**
  - 典型例子：MSHR 槽位全满、LSQ 满、单端口内存被 `IF` 与 `MEM` 同时抢、除法器正忙。
  - 经典解法：加硬件（加端口 / 加 MSHR 槽位）；资源占满时只能 **Stall（停顿）**。
- **Data Hazard（数据冒险）** -> **后条指令要等前条指令算出的原料**
  - 典型例子：**Load-Use**（先 Load 读数据，紧接着 Add 立刻用它的结果）。
  - 经典解法：**Forwarding（前递）** 绕过写回直接送数；绕不过则 **Stall**。
- **Control Hazard（控制冒险）** -> **分支/跳转还没算完，提前取指走错路口**
  - 典型例子：`beq` / `jalr` 条件或目标未定，后面指令已提前进入流水线。
  - 经典解法：**Branch Prediction（分支预测）** 提前猜方向；猜错就 **Flush（冲刷）**。

## 关键权衡（Tradeoffs）

| 冒险类型 | 卡住根源 | 硬件扩容解法 | 主要代价 | 兜底动作 |
| :--- | :--- | :--- | :--- | :--- |
| **Structural** | 物理名额 / 部件冲突 | 加端口、加 MSHR / LSQ 槽位 | 面积、连线与 CAM 比较开销上升 | **Stall** |
| **Data** | 指令间数据依赖 | 加 Forwarding 旁路与 MUX | 额外多路选择器与布线拥塞 | **Stall** |
| **Control** | 分支方向未定 | 更强的 Branch Predictor | 预测表存储开销与恢复逻辑复杂度 | **Flush** |

## 避坑与边界

- **为什么 MSHR 全满是 Structural Hazard，而不是 Data Hazard？**
  虽然 MSHR 服务于访存 Miss 取数，但新指令被拦住的直接原因是**物理槽位（名额）被占满**，而非等待前一条指令算出的结果。凡是因“物理部件/队列/槽位/端口被占满”导致的停顿（如 MSHR 满、LSQ 满、端口冲突），全归为 Structural Hazard。
- **Forwarding 不能解决所有 Data Hazard**：像 Load-Use 这类必须等内存返回数据的场景，即便有前递也绕不过，仍需插入 Stall。
- **Stall 与 Flush 别混用**：Structural / Data Hazard 靠 **Stall** 原地等条件满足；Control Hazard 猜错路径后必须 **Flush** 作废已取进来的错误指令。

## 10 秒自测

1. 新指令触发 Cache Miss，但此时 MSHR 槽位全满导致流水线停顿，这属于哪类 Hazard？
<details><summary>点击核对要点</summary>属于 <strong>Structural Hazard（结构冒险）</strong>。判断看直接原因：卡住是因为物理名额（MSHR 槽位）耗尽，而不是在等前置指令的计算结果。</details>

2. 哪类 Hazard 在猜错或判断失误时不是单纯 Stall，而是需要 Flush？
<details><summary>点击核对要点</summary><strong>Control Hazard（控制冒险）</strong>。当 Branch Prediction 猜错分支方向时，提前取进流水线的错误路径指令必须被 <strong>Flush</strong> 清除。</details>
