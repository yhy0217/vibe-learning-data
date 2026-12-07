---
id: nmx750b05634t
title: 流水线 Freeze 与 Flush 寄存器判定
summary: 用两步判定法区分流水线阶段 X 的 prev/X 与 X/next 寄存器在暂停、误预测与异常时的冻结、清空与放行。
tags: [Pipeline, Hazard Control, RTL, ECE 320]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx727ahrqo11
sourceThread: mx57abouuvo6
sourceSelection: 后面的年轻指令还要不要？（要就冻 prev/X 及上游，不要就清 prev/X 及上游） 以及 当前阶段 X 这条指令自己能不能往下交差？（没做完或出错就清 X/next，合法做完就放行 X/next）。
createdAt: "2026-12-03T05:51:42.773Z"
updatedAt: "2026-12-03T05:51:42.773Z"
---

## 核心定位

解决流水线（Pipeline）在发生暂停、分支预测错误或异常时，**该锁住还是清空哪一级流水线寄存器（Pipeline Register）**的控制逻辑问题。本质是把「上游年轻指令的去留」与「当前阶段 `X` 指令的合法性」解耦，避免写 RTL 时误杀合法指令或漏清错误副作用。

## 结构骨架

当阶段 `X` 触发事件时，不死背「Freeze 找输入、Flush 找输出」，按**两步判定法**直接映射到寄存器控制信号：

1. **左侧 `prev/X` 及更上游（Younger Instructions / 年轻指令）**
   - 问：后面的年轻指令还要不要？
   - 要 -> **Freeze（冻结）** `prev/X` 及更上游，原地保住等待中的指令。
   - 不要 -> **Flush（清空）** `prev/X` 及更上游，杀掉误取或无效的年轻指令。
2. **右侧 `X/next`（Current Instruction / 当前阶段 `X` 指令）**
   - 问：阶段 `X` 这条指令自己能不能往下交差？
   - 没做完或出错 -> **Flush / Inject Bubble（清空注入 NOP 气泡）** `X/next`，阻断它溜进下一级。
   - 合法做完 -> **Pass（放行）** `X/next`，让它继续流向后续阶段完成写回等动作。

## 关键权衡（Tradeoffs）

三类常见事件在 `prev/X` 与 `X/next` 上的控制组合对比：

| 触发事件（阶段 `X`） | `prev/X` 及更上游 | `X/next` | 核心目的 |
| --- | --- | --- | --- |
| **Stall（暂停）** | **Freeze（冻）** | **Flush（清为 NOP）** | 保住上游等待中的指令，同时防止未算完的当前指令溜进下一级 |
| **Branch Misprediction（分支预测错误）** | **Flush（清）** | **Pass（放行）** | 杀掉误取的年轻指令，但保留合法的分支指令本身继续向后执行 |
| **Exception（异常）** | **Flush（清）** | **Flush（清）** | 同时杀掉年轻指令与出错指令本身，杜绝架构副作用 |

## 避坑与边界

- **「Freeze 管输入、Flush 管输出」只对了一半**：Freeze 确实是锁住 `prev/X` 及更上游，但 **Flush 并不只作用于 `X/next`**——分支预测错误只清左不清右，Stall 左冻右清，异常则是左右全清。
- **Branch Misprediction 绝对不能清 `X/next`**：阶段 `X` 里的分支/跳转指令本身是合法的。例如 `jalr` 即使触发了错误路径清空，它自身仍需通过 `X/next` 继续流到 `WB` 阶段写回 `ra`。
- **Exception 必须同时清 `X/next`**：若只清 `prev/X` 及上游而漏清 `X/next`，阶段 `X` 中出错的那条指令会继续流向后续阶段，留下非法的架构副作用。

## 10 秒自测

1. **阶段 `X` 的 `jalr` 发生 Branch Misprediction 时，`prev/X` 与 `X/next` 分别怎么处理？**
   <details><summary>点击核对要点</summary>清空 `prev/X` 及更上游（杀掉误取的年轻指令），但必须**放行 `X/next`**，因为 `jalr` 本身是合法指令，还要继续流到 `WB` 写回 `ra`。</details>

2. **为什么 Stall 冻结了 `prev/X` 及上游后，还要把 `X/next` 清成 NOP 气泡（Inject Bubble）？**
   <details><summary>点击核对要点</summary>因为阶段 `X` 里的当前指令还没算完，必须清空 `X/next` 注入气泡，防止未完成的指令状态溜进下一级。</details>
