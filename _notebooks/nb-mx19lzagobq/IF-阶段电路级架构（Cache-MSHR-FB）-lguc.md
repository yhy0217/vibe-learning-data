---
id: nmxe1y0aolguc
title: IF 阶段电路级架构（Cache/MSHR/FB）
summary: 拆解 CPU IF 阶段的 VIPT 查表、MSHR 非阻塞回填、Fetch Buffer 指令对齐电路与全局流控机制。
tags: [ECE 320, RISC-V, IF Stage, Microarchitecture]
sourceTopic: mx0yus8ao10
sourceTitle: "Unit 0-3: Course Overview & RISC-V Overview"
sourceQa: mxcpss7gcqxv
sourceThread: mxb82y1qqczf
createdAt: "2026-12-08T02:00:19.968Z"
updatedAt: "2026-12-08T02:00:19.968Z"
---

## 核心定位

CPU 的 **IF（Instruction Fetch，取指）** 阶段本质上是**「前端查表与缺失回填 + 后端队列缓冲与指令切片」**的时序与组合电路。它核心解决两大瓶颈：前端按块取指（16B/拍）与后端变长消费（2B/4B）的速率失配，以及 L1 I-Cache 缺失时的流水线停顿。

## 结构骨架

### 1. 前半段：取指与非阻塞回填（PC -> I-Cache / MSHR）
- **PC 更新**：`PC Register`（D-FF，受 `PC_en` 使能）由 **3:1 `PC Next MUX`** 驱动，优先级为 `EX Redirect`（纠错）> `BPU`（分支预测）> 顺序 `+16`。
- **VIPT（Virtually Indexed, Physically Tagged，虚索引实标签）**：并行访问 **I-TLB** 与 **4-way L1 I-Cache SRAM**。
- **命中路径**：4 路 Tag `==` 比较生成 `Way_Hit[3:0]` -> **Way MUX (4:1)** 选出 64B 命中路 -> **Block MUX (4:1)** 按 `Offset[5:4]` 切出 **16B Fetch Block（取指块）**。
- **缺失路径**：
  - **MSHR（Miss Status Holding Register，缺失状态保持寄存器）**：登记缺失行物理地址 `PA`、有效位 `V` 与目标路号，实现 **Non-blocking Cache（非阻塞缓存）**。
  - **Line Fill Buffer (64B)**：先攒齐 L2/主存返回的整条 64B 缓存行再一次性写入 SRAM；同时经 **Refill Bypass MUX (2:1)** 直通后端。

### 2. 后半段：缓冲队列与指令切片（Fetch Buffer -> IF/ID）
- **Fetch Buffer（环形 FIFO，如 4×16B）**：由 `Wr_Ptr` / `Rd_Ptr` 维护并生成 `FB_Full`，解耦前端 16B 写入与后端译码速率差。
- **跨界对齐与 RVC 解压**：
  - **Alignment MUX**：按 `Rd_Offset` 移位拼接相邻双槽，处理跨 16B/64B 边界的指令。
  - **长度判定与解压**：检测 `bit[1:0] == 11` 区分 32 位标准指令与 16 位 **RVC（RISC-V Compressed）** 压缩指令，经组合解压器与 **Final Inst MUX (2:1)** 统一输出 32 位指令。
- **IF/ID Pipeline Register**：时钟上升沿锁存 `Inst[31:0]`、`PC`、`Pred`、`Valid`（带 `en` / `flush` 控制）。

### 3. 全局控制闭环
- **反压停顿（Stall）**：`FB_Full`（`Wr_Ptr == Rd_Ptr` 判满）或 Cache Miss 且 MSHR 满 -> 拉低 `PC_en` 冻结 PC。
- **分支冲刷（Flush）**：EX 发现预测错误 -> 单拍清零 **Fetch Buffer** 与 **IF/ID**，并切通 `PC Next MUX` 的 `EX Redirect`。

## 关键权衡（Tradeoffs）

| 设计维度 | 方案 A | 方案 B | 核心权衡 |
| :--- | :--- | :--- | :--- |
| **IF 流水深度** | 单拍完成（教学核） | 切分 **IF1 / IF2** 两拍（3~5 GHz 高频核） | 缩短单拍组合路径（~0.25ns 内），换取高主频，但增加分支误预测惩罚 |
| **缺失处理** | Blocking（阻塞） | **MSHR + Line Fill Buffer**（非阻塞） | 增加寄存器与比较面积，换取多缺失并行在途且不堵 SRAM 读端口 |
| **回填送数** | 先写 SRAM 再重读 | **Refill Bypass MUX** 直通 | 增加 1 级 2:1 MUX，省去缺失返回后 1 拍重读延迟 |

## 避坑与边界

- **忽略 RVC 导致的跨界劈裂**：引入 16 位 RVC 后，32 位指令不再保证 4B 对齐，可能横跨两个 16B 槽甚至 64B 缓存行，必须靠 Fetch Buffer 相邻双槽 + Alignment MUX 拼接。
- **PC Next MUX 优先级写反**：`EX Redirect` 必须拥有最高优先级，否则发生分支误预测时无法在同一拍覆盖 `BPU` 预测流。
- **边收边写 SRAM**：L2 返回数据若分拍直接写 SRAM 会长期占用端口并堵死正常取指，必须先在 **64B Line Fill Buffer** 攒满整行再一次性回写。

## 10 秒自测

1. 后端堵车与 EX 发现分支猜错时，分别通过哪条控制线联动前后端电路？
2. 高频 CPU（如 BOOM）将前半段切成 IF1 / IF2 时，级间寄存器插在哪里？

<details><summary>点击核对要点</summary>

1. **后端堵车 / MSHR 满**：触发反压信号拉低 `PC_en` 冻结 PC；**EX 分支猜错**：拉高全局 `Flush` 在同一拍清零 Fetch Buffer 与 IF/ID 寄存器，同时拨动 `PC Next MUX` 选择 `EX Redirect`。
2. 插在 **Tag/Data SRAM 输出端与 Tag 比较器之间**：IF1 并行读 I-TLB、Tag/Data SRAM 与 BTB；IF2 完成 `==` 比较、Way/Block MUX 选择及写 Fetch Buffer（若 Miss 则启动 MSHR）。

</details>
