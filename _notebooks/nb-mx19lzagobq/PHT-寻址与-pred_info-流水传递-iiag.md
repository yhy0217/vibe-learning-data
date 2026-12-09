---
id: nmxffkfb0iiag
title: PHT 寻址与 pred_info 流水传递
summary: 解析 PHT 无 Tag 直接寻址结构，以及 pred_info 随流水线传递供 EX 核对更新与 FTQ 面积优化。
tags: [Branch Prediction, PHT, pred_info, FTQ, ECE 320]
sourceTopic: mx0yus8ao10
sourceTitle: "Unit 0-3: Course Overview & RISC-V Overview"
sourceQa: mxffhq46b2la
sourceThread: mxb82y1qqczf
createdAt: "2026-12-09T01:09:27.036Z"
updatedAt: "2026-12-09T01:09:27.036Z"
---

## 核心定位

解决分支指令在 **IF 预测**与 **EX 结算**之间的跨周期状态对齐瓶颈：通过 **PHT（Pattern History Table，模式历史表）** 无 Tag 直接寻址快速给出 2-bit 预测，并用 **`pred_info`（Branch Metadata，分支预测档案袋）** 随指令流向 EX，完成核对、更新与错误恢复。

## 结构骨架

### 1. PHT 硬件结构（$2^k \times 2\text{-bit}$ 1R1W SRAM）
- **无 Tag、无比较器、无 Hit/Miss**：直接把 $k$-bit 索引 `idx` 作为 SRAM 地址，每次查询必读出 2-bit 饱和计数器。
- **IF 阶段（读）**：$\text{idx} = \text{PC}_{\text{low } k} \oplus \text{GHR}$ 接入 PHT 的 `rd_addr`，吐出 2-bit 预测值。
- **EX 阶段（写）**：将随流水线传来的 `pred_info.pht_idx` 接入 `wr_addr`，写回更新后的 2-bit 计数器。

### 2. `pred_info`（Branch Metadata）核心字段

| 字段 | 位宽 | 作用（为何必须带到 EX） |
| :--- | :--- | :--- |
| `pht_idx` | $k$-bit | 记录 IF 时的 $\text{PC} \oplus \text{GHR}$，作为 EX 写回 PHT 的 `wr_addr` |
| `old_cnt` | 2-bit | 保存 IF 读出的旧计数，EX 直接算 $\text{old\_cnt} \pm 1$，**省掉 EX 重读 PHT 的读端口** |
| `pred_taken` / `pred_target` | 1-bit / 32-bit | 与 EX 真实跳转结果比对，判定预测对错（Misprediction） |
| `ghr_snapshot` | $k$-bit | 前端推测性更新 GHR 时，预测失败靠它一键回滚 GHR |

## 关键权衡（Tradeoffs）

每级流水线寄存器若都携带完整 `pred_info`（数十上百 bit），普通指令（如 `add`）也会白白占用大量触发器（FF）面积。

| 方案 | 流水线寄存器载荷 | 面积开销 | 适用场景 |
| :--- | :--- | :--- | :--- |
| **直传 `pred_info`** | 完整 Metadata（数十~上百 bit） | 高（非分支指令也背负） | 简单顺序五级流水线 / 教学 CPU |
| **FTQ（Fetch Target Queue，取指目标队列）间接层** | 仅传 `FTQ_ID`（4~6 bit） | 低（Metadata 集中存共享小表） | 现代高性能乱序 CPU（EX 凭 `FTQ_ID` 查表） |

## 避坑与边界

- **EX 不能重新计算 `pht_idx`**：等分支到达 EX 时，前端早已取了多条新分支并移位改写了全局 **GHR**；不把 IF 时的 `pht_idx` 存下来，EX 根本找不回当年查的那一格。
- **PHT 没有 Hit/Miss 概念**：不要把 PHT 和 Cache / BTB 混淆；PHT 不存 Tag，输入 $k$-bit 地址一定命中某一行（不同分支映射到同一格属于 Aliasing 冲突，而非 Miss）。
- **省读端口的小技巧**：不带 `old_cnt` 也能更新，但 EX 就得先读一次 PHT 再写回，多耗一个 SRAM 读端口或引入结构冒险。

## 10 秒自测

1. **为什么 EX 阶段更新 PHT 时，必须使用随流水线传过来的 `pred_info.pht_idx`，而不能用 EX 的 PC 和当前 GHR 重新异或？**
   <details><summary>点击核对要点</summary>因为前端在后续周期已经取了新分支并修改了全局 GHR，当前 GHR 已不是该分支在 IF 阶段查询 PHT 时的值，重算会写错表项。</details>

2. **现代乱序 CPU 引入 FTQ 后，逻辑上和把 `pred_info` 塞进每级流水线寄存器有什么区别？**
   <details><summary>点击核对要点</summary>逻辑完全等价，都是把 IF 的预测档案留给 EX 核对与更新；区别在于物理存储从每级流水线的触发器搬到了旁边的共享表 FTQ，流水线只需传递 4~6 bit 的 FTQ_ID，大幅节省触发器面积。</details>
