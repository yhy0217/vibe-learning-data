---
id: nmx76egswwaz9
title: RV32I 寄存器分工与 Caller/Callee
summary: RV32I ABI 按用途划分 32 个寄存器，并用 Caller/Callee-saved 减少调用压栈开销。
tags: [RISC-V, ABI, Calling Convention, 寄存器]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx5cnak2on2v
sourceThread: mx57abouuvo6
createdAt: "2026-12-03T06:30:43.088Z"
updatedAt: "2026-12-03T06:30:43.088Z"
---

## 核心定位
CPU 只有一套 32 个物理寄存器供所有函数共享。**ABI（Application Binary Interface，应用二进制接口）**通过划分寄存器用途与 **Caller-saved / Callee-saved（调用者 / 被调用者保存）** 责任，在防止数据互相覆盖的同时，避免每次函数调用都将 32 个寄存器全量压栈。

## 结构骨架
### 1. 五大功能用途
- **常数 0（Constant Zero）**：`zero`（`x0`）硬件焊死为 0，写入无效，用于清零、构造伪指令或丢弃无用结果。
- **控制与指针（Control & Pointers）**：
  - `ra`（`x1`，**Return Address**）：保存函数返回地址。
  - `sp`（`x2`，**Stack Pointer**）：指向当前栈顶。
  - `gp` / `tp`（`x3` / `x4`，**Global / Thread Pointer**）：分别指向全局数据区与线程私有数据区。
- **参数与返回值（Arguments / Return）**：`a0`–`a7`（`x10`–`x17`）传递前 8 个参数；`a0`–`a1` 兼作返回值。
- **临时草稿（Temporaries）**：`t0`–`t6`（`x5`–`x7`, `x28`–`x31`）存中间计算结果，跨调用不保值。
- **长期保存（Saved Registers）**：`s0`–`s11`（`x8`–`x9`, `x18`–`x27`）存跨调用仍需使用的局部变量；`s0` 常兼作 `fp`（**Frame Pointer**，栈帧底指针）。

### 2. RV32I 32 寄存器速查表
| 硬件编号 | ABI 符号名 | 用途 | 保存责任（Saver） |
| :--- | :--- | :--- | :--- |
| `x0` | `zero` | 硬连线恒为 0 | 不可改写 |
| `x1` | `ra` | **Return Address**（返回地址） | Caller-saved |
| `x2` | `sp` | **Stack Pointer**（栈指针） | Callee-saved |
| `x3` | `gp` | **Global Pointer**（全局指针） | 全局固定 |
| `x4` | `tp` | **Thread Pointer**（线程指针） | 线程固定 |
| `x5`–`x7` | `t0`–`t2` | **Temporaries**（临时寄存器） | Caller-saved |
| `x8` | `s0` / `fp` | **Saved / Frame Pointer** | Callee-saved |
| `x9` | `s1` | **Saved register** | Callee-saved |
| `x10`–`x11` | `a0`–`a1` | **Arguments / Return values** | Caller-saved |
| `x12`–`x17` | `a2`–`a7` | **Arguments**（第 3–8 个参数） | Caller-saved |
| `x18`–`x27` | `s2`–`s11` | **Saved registers** | Callee-saved |
| `x28`–`x31` | `t3`–`t6` | **Temporaries**（临时寄存器） | Caller-saved |

## 关键权衡（Tradeoffs）
| 维度 | Caller-saved（`t0`–`t6`, `a0`–`a7`, `ra`） | Callee-saved（`s0`–`s11`, `sp`） |
| :--- | :--- | :--- |
| **谁负责存/取** | 调用方在 `call` 前保存、返回后恢复 | 被调方在入口保存、返回前恢复 |
| **适用变量** | 两句代码间的短生命周期中间值 | 跨越一次或多次函数调用的局部变量 |
| **核心收益** | 叶函数（Leaf Function）可直接使用，**零压栈开销** | 调用方跨调用保值，无需每次调用前反复备份 |

## 避坑与边界
- **`ra` 虽属 Caller-saved，但非叶函数必须自己压栈**：调用子函数会覆写当前 `ra`，因此只要函数内部还会调用别人，它自己就是 Caller，必须在调用前把 `ra` 存到栈上。
- **`s` 寄存器按需保存（Lazy Save）**：被调方并非一进门就存全部 `s0`–`s11`，只有**实际会改写**的 `s` 寄存器才需要入栈与出栈恢复。
- **`a0`–`a7` 跨调用不保值**：被调函数可自由覆写参数寄存器；若调用方在调用返回后仍需原参数，须提前备份或存入 `s` 寄存器。

## 10 秒自测
1. 一个函数只做纯算术计算、不调用任何子函数（叶函数），编译器应优先给它的局部变量分配 `t` 还是 `s` 寄存器？为什么？
<details><summary>点击核对要点</summary>优先分配 <code>t</code>（及空闲的 <code>a</code>）寄存器。因为它们是 Caller-saved，叶函数可直接覆写，完全省去入口压栈和出口恢复的内存开销。</details>

2. 某变量在函数内要跨越两次子函数调用才用完，放在 `t0` 和 `s1` 中有何区别？
<details><summary>点击核对要点</summary>放 <code>t0</code> 时，调用方必须在每次调用前手动保存、返回后恢复（易增加栈访存）；放 <code>s1</code> 时，被调方保证返回后 <code>s1</code> 原样不变，调用方只需在自己函数首尾统一处理一次 <code>s1</code>。</details>
