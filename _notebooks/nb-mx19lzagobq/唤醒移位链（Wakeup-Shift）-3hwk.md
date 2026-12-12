---
id: nmxkx67y23hwk
title: 唤醒移位链（Wakeup Shift）
summary: 按执行流水线建一条同步移位寄存器，像影子传送带一样跟踪多周期在飞指令的 Tag，实现零冲突精准唤醒。
tags: [Superscalar, Wakeup, RTL, Pipeline]
sourceTopic: mxhl1513ver
sourceTitle: "Unit 10: Superscalar"
sourceQa: mxkuv90a9sqs
sourceThread: mxktwsw3z2vs
createdAt: "2026-12-12T21:21:08.282Z"
updatedAt: "2026-12-12T21:21:08.282Z"
---

## 核心定位

在 Superscalar（超标量）乱序处理器中，多周期流水线部件（如乘法器 `Mul Pipe`）每拍都能发射新指令。**Wakeup Shift Register（唤醒移位链）**本质上是一条与执行流水线步调完全一致的**影子传送带**，用来跟踪所有在飞（in-flight）指令的目的物理寄存器 Tag，在结果就绪前精准广播唤醒后续依赖指令。

## 结构骨架

- **按执行端口构建（Per-Pipe，而非 Per-Reg）**：每条多周期执行流水线配一条深度等于延迟拍数（`DELAY`）的移位链。
- **单拍数据结构**：每一级保存 `{valid, dst_preg}`——`valid`（1-bit）标记该拍是否真的发射了指令，`dst_preg` 存目的物理寄存器编号（Tag）。
- **逐拍推进与唤醒**：
  1. **发射注入（Issue）**：指令进入 `Mul Pipe` 时，将其 Tag 和 `valid=1` 塞进移位链第 0 级；若本拍空闲则塞 `valid=0`。
  2. **同步右移（Shift）**：每个时钟沿所有级联 DFF 同步右移一格（如 `Cycle 1` 进 `P12`、`Cycle 2` 进 `P19`）。
  3. **链尾广播（Wakeup）**：到达链尾时若 `valid==1`，直接弹出 Tag 广播唤醒等待指令（如 `Cycle 4` 弹出 `P12`，`Cycle 5` 自动弹出 `P19`）。

```verilog
// 按执行管道（如 Mul Pipe）建移位链，而非按 P12 单独建
reg [PREG_W-1:0] pipe_tag_shift   [0:DELAY-1];
reg              pipe_valid_shift [0:DELAY-1];
```

## 关键权衡（Tradeoffs）

| 维度 | Shift Register（移位链） | Countdown Counter（倒计时器） |
| :--- | :--- | :--- |
| **流水线并发** | 原生支持每拍连续发射，多条在飞指令各占一格、永不打架 | 单个计数器一次只能盯一条指令，多条并发需要大量独立计数器 |
| **电路面积与时序** | 纯 DFF 线连线，无额外组合逻辑，面积最省、时序最快 | 需要减法器与归零判断电路，消耗更多面积与延迟 |

## 避坑与边界

- **不是按物理寄存器建链**：容易误写成专门给 `P12` 建一条 `P12_shift`。实际上移位链属于**执行端口（Pipe）**，不同周期发射的 `P12`、`P19`、`P27` 共用同一条传送带依次排队通过。
- **别漏掉 `valid` 位**：流水线不是每拍都有指令发射，必须配 1-bit `valid` 随 Tag 一起移位，否则空拍会把残留的旧 Tag 误广播出去。

## 10 秒自测

1. 如果 `Cycle 1` 发了 `MUL P12`、`Cycle 2` 紧接着发了 `MUL P19`（假设延迟 3 拍），移位链怎么保证两条指令的唤醒不打架？
<details><summary>点击核对要点</summary>两条指令在相邻时钟沿依次进入同一条移位链，在链上相差一格同步右移；<code>Cycle 4</code> 链尾先弹出 <code>P12</code>，<code>Cycle 5</code> 链尾紧接着弹出 <code>P19</code>，每拍一个，永不打架。</details>

2. 相比倒计时器（Counter），移位链在硬件电路上省掉了什么？
<details><summary>点击核对要点</summary>省掉了计数器里的减法器电路，只剩纯 DFF 线连线，更快也更省面积。</details>
