---
id: nmxgvzzafp6c7
title: CISC 微程序控制（Microcode）
summary: 用 Control ROM 与 μPC 替代复杂硬布线 FSM，以查表和定序位优雅实现 CISC 宏指令的多拍控制信号。
tags: [Control Unit, Microcode, CISC, Datapath]
sourceTopic: mxbjd0hcwtp
sourceTitle: "Unit 4: datapath"
sourceQa: mxgvy3rl0504
sourceThread: mxgvaoc87jtm
createdAt: "2026-12-10T01:37:12.807Z"
updatedAt: "2026-12-10T01:37:12.807Z"
---

## 核心定位

解决 **CISC** 架构下 **Hardwired FSM（硬布线有限状态机）** 组合逻辑爆炸的瓶颈：与其每拍用庞大的逻辑门网硬算“下一状态 + 上百根控制信号”，不如把每条 **Macroinstruction（宏指令）** 拆成一段 **Microinstructions（微指令）** 存进 **Control ROM**，把硬件控制逻辑转化为“查表 + 顺序读取”。

## 结构骨架

- **入口映射（Dispatch）**：`Opcode` -> 查小型 **Dispatch Table（入口映射表）** -> 得到该宏指令在 ROM 中的起始地址，装入 **`μPC`（Microprogram Counter，微程序计数器）**。
- **逐拍执行（Fetch Microcode）**：每拍按 `μPC` 从 Control ROM 读出一行，直接输出该拍所需的全部控制信号。
- **下一微指令定序（Sequencing）**：每行 ROM 末尾附带 **Sequencing Bits（定序控制位）**，驱动 `μPC` 前方的 MUX 做三选一：
  1. **顺序推进**：`μPC + 1`（最常见，按拍往下读）。
  2. **宏指令结束**：跳回 ROM 第 `0` 行的 `Fetch` 微程序，取下一条宏指令。
  3. **微分支 / 内部循环（Micro-branch）**：如 CISC 的 `REP MOVSB`，在计数器归零前跳回本段微程序开头循环拷贝。

## 关键权衡（Tradeoffs）

| 维度 | Hardwired FSM（硬布线） | Microprogrammed（微程序） |
| :--- | :--- | :--- |
| **核心实现** | 组合逻辑门网同时算 Next State 与控制信号 | Control ROM + Dispatch Table + `μPC` + MUX |
| **设计复杂度** | CISC 指令与特例一多，逻辑网直接失控 | 结构规整，增改指令只需改 ROM 微码 |
| **典型适用** | 指令规整、状态少的精简控制（如 RISC） | 变长、多拍、特例多的复杂指令集（CISC） |

## 避坑与边界

- **不是纯 Counter 傻傻加一**：`μPC` 并非只能 `μPC + 1`。没有每行末尾的 **Sequencing Bits** 和前端 MUX，就无法在指令结束时回到 `Fetch`，也无法实现 `REP MOVSB` 这类微循环。
- **区分 `PC` 与 `μPC`**：`PC` 指向主存里的宏指令（汇编指令）；`μPC` 指向 Control ROM 里的微指令行号，一条宏指令通常对应多个 `μPC` 周期。
- **查表只在入口发生一次**：不需要每拍都用 Opcode 查 Dispatch Table，只在 `Fetch`/译码完进入该宏指令时查一次起始地址，后续由 Sequencing Bits 接管。

## 10 秒自测

1. 在 Microprogrammed Control 中，如果去掉每行 ROM 末尾的 Sequencing Bits，只保留一个 `μPC + 1` 计数器，会出现哪两个致命问题？
<details><summary>点击核对要点</summary>
① 宏指令执行完后不知道何时跳回 ROM 第 0 行的 `Fetch` 微程序，会一路越界读到下一条宏指令的微码里；② 无法做条件微分支（Micro-branch），像 `REP MOVSB` 这种需要内部循环的 CISC 指令无法实现。
</details>
