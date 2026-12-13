---
id: nmxl6a1wape72
title: Branch Mask（分支掩码）精准清流水线
summary: 用定宽位向量标记指令依赖哪些未决分支，在乱序后端猜错时实现同拍精准 Squash 且不误杀分支自身。
tags: [Superscalar, Branch Mask, Out-of-Order]
sourceTopic: mxhl1513ver
sourceTitle: "Unit 10: Superscalar"
sourceQa: mxl66o59ndax
sourceThread: mxl5mpb45tfx
createdAt: "2026-12-13T01:36:03.610Z"
updatedAt: "2026-12-13T01:36:03.610Z"
---

## 核心定位
在乱序执行（Out-of-Order, OoO）处理器中，多条分支会同时处于未决（in-flight）状态，错路指令散落在 `IQ` 和多条执行流水线里。`Branch Mask（分支掩码）` 是一个随指令穿行后端的**定宽位向量（Fixed-Width Bit-Vector）**，用来标记每条指令受哪些未决分支管辖，使分支猜错时能**单拍精准 Squash（清除）**年轻的错路指令，避免整条流水线陪葬。

## 结构骨架
- **Rename / Dispatch（分配与打标）** -> 遇到分支时分配一个空闲槽位 `Own_Bit = k`，同时对映射表拍快照，并将全局活跃掩码的第 $k$ 位置 `1`。
  - **零成本防误杀**：分支自己携带的 `Branch Mask` 里 `mask[k] = 0`（只继承比它更老分支的 bit），从它**下一条指令**起 `mask[k]` 才置 `1`。
- **IS / IQ & EX Pipes（乱序随行）** -> `Branch Mask` 跟着每条指令穿过 `Issue Queue（发射队列）` 与各条 `Execution Pipes（执行流水线）`。
- **EX 分支解析（单 bit 广播）**：
  - **预测正确（Resolve）**：广播 `Clear bit k`，后端所有指令把 `mask[k]` 清零，回收第 $k$ 号槽位给后续分支复用。
  - **预测错误（Mispredict）**：广播 `Kill bit k`，后端并行两路清理：
    - `IQ` & `Execution Pipes`（乱序结构）：每个槽位并行检查 `mask[k] == 1`，命中即同拍 invalidate；分支自身因 `mask[k] == 0` 天然幸免。
    - `ROB`（按序环形队列）：不扫掩码，直接将 `ROB Tail` 指针回滚到该分支之后整段截断，并恢复对应快照。

## 关键权衡（Tradeoffs）
| 方案 | 误预测恢复延迟 | 硬件开销 | 典型取舍 |
| :--- | :--- | :--- | :--- |
| **Branch Mask + Snapshot（选择性精准清除）** | 低（EX 发现即单拍 Squash，立刻重定向取指） | 较高（每条指令随身带 $N$-bit 掩码 + $N$ 份映射表快照；最多支持 $N$ 条未决分支，满额需 Stall） | 现代高性能 Superscalar OoO 标配 |
| **等 ROB Commit 再 Flush（延迟全清）** | 高（错路长期占用执行资源，等到分支提交才清） | 低（无需 `Branch Mask` 与多份快照） | 面积极度受限或简化教学用 OoO 核 |

## 避坑与边界
- **不是不定长，也不存 Taken / Not-Taken**：硬件里 `Branch Mask` 宽度固定为 $N$（如 $4$ 或 $8$ bit）；`mask[k] = 1` 只代表“我比第 $k$ 号未决分支年轻、依赖它的预测”，**不代表**该分支预测跳转与否。
- **在 Rename / Dispatch 打标，而非 Fetch**：只有重命名阶段才同步认领 `Own_Bit` 并拍状态快照；若 $N$ 个 bit 全满，前端必须在 Rename 停顿（Stall）等老分支解析释放。
- **清 ROB 靠指针截尾，不靠比 Mask 长度**：`IQ` 和执行流水线是乱序的，必须靠 `mask[k] == 1` 并行精准拍死；`ROB` 本身严格按程序顺序排列，直接回退 `Tail` 指针即可。
- **为何不误杀分支自己**：分支认领 `Own_Bit = k` 时，自身 `mask[k]` 保持 `0`，只给后续年轻指令置 `1`，广播 `Kill bit k` 时天然豁免，连“排除自己”的比较电路都省了。

## 10 秒自测
1. 分支 `B2` 在 Rename 认领 `bit 2`，为什么在 `EX` 发现猜错并广播 `Kill bit 2` 时，不需要额外比较器来防止误杀 `B2` 自己？
<details><summary>点击核对要点</summary>`B2` 自身携带的 `Branch Mask` 中 `bit 2 = 0`（它只继承更老分支的 bit，另存 `Own_Bit = 2`），从 `B2` 之后的下一条指令才把 `bit 2` 置 `1`。因此 `Kill bit 2` 只命中比 `B2` 年轻的指令，`B2` 天然不会被清掉。</details>

2. 如果 `Branch Mask` 宽度为 $4$ bit，流水线里同时遇到第 $5$ 条未决分支会发生什么？
<details><summary>点击核对要点</summary>4 个分支槽位已全部占满，前端必须在 Rename / Dispatch 阶段 Stall（停顿），直到某条更老的分支在 EX 解析完成并广播 `Clear bit` 回收出空槽。</details>
