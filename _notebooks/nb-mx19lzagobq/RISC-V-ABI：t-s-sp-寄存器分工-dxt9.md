---
id: nmx9p1vrddxt9
title: RISC-V ABI：t/s/sp 寄存器分工
summary: 通过软契约将寄存器拆为 Caller/Callee-saved，在独立编译下实现双向懒惰保存，最小化压栈访存。
tags: [RISC-V, Calling Convention, ABI, 寄存器分配]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx9ojzspm802
sourceThread: mx57abouuvo6
createdAt: "2026-12-05T00:48:21.002Z"
updatedAt: "2026-12-05T00:48:21.002Z"
---

## 核心定位

解决 **Separate Compilation（独立编译）** 下 Caller（调用者）与 Callee（被调者）的**双向信息不对称**，将昂贵的 **Stack Spill/Reload（压栈/弹栈访存）** 降至最低。本质是 **ABI（Application Binary Interface，应用程序二进制接口）** 制定的一套软契约，通过**双向懒惰保存（Lazy Saving）**让双方在大多数场景下实现 0 访存。

## 结构骨架

- **寄存器角色分工（纯软件约定）**
  - `t0–t6`、`a0–a7` -> **Caller-saved（调用者保存 / 临时草稿区）**：Callee 随意覆写；若 Caller 调完仍需使用，由 Caller 自行压栈。
  - `s0–s11` -> **Callee-saved（被调者保存 / 原样归还区）**：Caller 放心跨调用存放；Callee 仅在真要动用时进门压栈、出门弹回。
  - `sp`（Stack Pointer，栈指针）-> **Callee-saved**：Callee 进门 `addi sp, sp, -N` 开栈帧，出门 `addi sp, sp, +N` **0 访存还原**。
- **编译器 Register Allocation（寄存器分配）映射**
  - **短命变量**（Live Range 不跨 `jal`）-> 分配 `t` 组 -> Caller 调完即作废（Dead）不存，Callee 直接覆写不存（**双向 0 压栈**）。
  - **长命变量**（Live Range 跨 `jal`，如循环变量 `i`）-> 分配 `s` 组 -> Caller 循环内 0 压栈；Callee 只要 `t/a` 够用就不碰 `s` 组（**按需买单**），外层仅在函数进出门各存/取 1 次。
- **Leaf Function Optimization（叶子函数优化）**
  - 不再调用其他函数的短小函数，仅靠 15 个 Caller-saved（`t0–t6`, `a0–a7`）即可完成计算 -> 不动 `s`、不覆写 `ra`、甚至不开栈帧（不动 `sp`），全程 **0 访存**。

## 关键权衡（Tradeoffs）

| 方案 | 核心瓶颈（信息不对称） | 典型代价 |
| :--- | :--- | :--- |
| **全由 Callee 保存** | Callee 不知 Caller 哪些值已 **Dead（作废）** | 叶子函数也被迫保守压栈/弹栈，制造海量无效访存 |
| **全由 Caller 保存** | Caller 不知 Callee 内部是否会碰到该寄存器 | 循环内跨调用的长命变量每次 `jal` 都被迫反复压栈 |
| **混合拆分（ABI 方案）** | 双向懒惰保存（短命放 `t`，长命放 `s`） | 叶子函数常达 0 访存；仅在真发生寄存器冲突时按需买单 |

## 避坑与边界

- **硬件无特权，纯属软契约**：CPU 物理电路中 `x1`–`x31` 完全一致（仅 `x0` 硬连线恒为 0），硬件不认识 `t`/`s`/`sp`，也没有物理归属权。
- **`sp` 不能由 Caller 压栈保存**：若 Caller 把 `sp` 存进栈里，返回后连栈顶在哪都不知道（鸡生蛋死循环）；交给 Callee 用 `addi` 对称加减即可 0 访存复原。
- **打破独立编译即可打破 ABI**：标准 ABI 仅约束独立编译边界。对不对外暴露的内部函数（如 C 的 `static` 函数），编译器可通过 **Function Inlining（函数内联）** 或 **LTO / IPA-RA（跨过程寄存器分配）** 穿透边界，确知未修改的寄存器从而跳过压栈。

## 10 秒自测

1. 为什么循环内跨 `jal` 调用的计数器 `i` 放在 `s` 组，比全由 Caller 保存更省访存？
<details><summary>点击核对要点</summary>Caller 不知道 Callee 是否会用满寄存器；若全由 Caller 保存，循环内每次调用都被迫压栈/弹栈。放入 s 组后，只要 Callee 靠 t/a 组够用而不碰 s 组，循环内就是 0 次压栈；外层对 s 组的保存开销也被摊薄到函数进出门各 1 次。</details>

2. 什么情况下编译器可以打破 ABI 规定，默认某个 `t` 寄存器在调用后不会被破坏？
<details><summary>点击核对要点</summary>当独立编译的边界被打破时——例如 Function Inlining（函数内联），或针对内部 static 函数启用 LTO / IPA-RA（跨过程寄存器分配）。此时编译器同时可见 Caller 与 Callee 源码，能精准确认 Callee 未触碰该 t 寄存器，从而省去压栈。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 460"><defs><marker id="arr-g" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M0,1 L9,5 L0,9 Z" style="fill:var(--ink-2)"/></marker><marker id="arr-a" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M0,1 L9,5 L0,9 Z" style="fill:var(--accent)"/></marker></defs><text x="20" y="28" font-size="18" font-weight="bold" style="fill:var(--ink)">三种分工方案对比：如何让无意义的栈访问降到零</text><rect x="20" y="42" width="680" height="36" rx="6" style="fill:var(--paper);stroke:var(--rule);stroke-width:1"/><text x="34" y="65" font-size="14" style="fill:var(--ink)">场景：Caller 有长命变量 i 要跨调用保留；被调用的小函数 foo 只借用 2 个临时寄存器</text><rect x="20" y="92" width="136" height="106" rx="8" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.5"/><text x="32" y="126" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">全由 Caller 存</text><text x="32" y="150" font-size="14" style="fill:var(--ink-2)">所有寄存器</text><text x="32" y="172" font-size="14" style="fill:var(--ink-2)">都是草稿区</text><rect x="172" y="98" width="234" height="94" rx="8" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.5"/><text x="184" y="122" font-size="15" font-weight="bold" style="fill:var(--ink)">Caller（看不到 foo 内部）</text><text x="184" y="148" font-size="14" style="fill:var(--r-contrast)">每次调用前被迫把 i 压栈</text><text x="184" y="172" font-size="14" style="fill:var(--r-contrast)">返回后再从栈把 i 读回来</text><line x1="406" y1="145" x2="454" y2="145" marker-end="url(#arr-g)" style="stroke:var(--ink-2);stroke-width:1.5"/><text x="430" y="136" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">调用</text><rect x="458" y="98" width="242" height="94" rx="8" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.5"/><text x="470" y="122" font-size="15" font-weight="bold" style="fill:var(--ink)">Callee（小函数 foo）</text><text x="470" y="148" font-size="14" style="fill:var(--ink)">只用了 2 个寄存器就结束</text><text x="470" y="172" font-size="14" style="fill:var(--r-contrast)">根本没碰 i，白白读写了栈</text><rect x="20" y="212" width="136" height="106" rx="8" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.5"/><text x="32" y="246" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">全由 Callee 存</text><text x="32" y="270" font-size="14" style="fill:var(--ink-2)">所有寄存器</text><text x="32" y="292" font-size="14" style="fill:var(--ink-2)">都要原样还</text><rect x="172" y="218" width="234" height="94" rx="8" style="fill:var(--sheet);stroke:var(--rule);stroke-width:1.5"/><text x="184" y="242" font-size="15" font-weight="bold" style="fill:var(--ink)">Caller（省事但有废值）</text><text x="184" y="268" font-size="14" style="fill:var(--ink)">完全不用存 i，直接调用</text><text x="184" y="292" font-size="14" style="fill:var(--ink-2)">但手里旧临时值早就不用了</text><line x1="406" y1="265" x2="454" y2="265" marker-end="url(#arr-g)" style="stroke:var(--ink-2);stroke-width:1.5"/><text x="430" y="256" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">调用</text><rect x="458" y="218" width="242" height="94" rx="8" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.5"/><text x="470" y="242" font-size="15" font-weight="bold" style="fill:var(--ink)">Callee（不知哪些值已废）</text><text x="470" y="268" font-size="14" style="fill:var(--r-contrast)">进门被迫把 2 个寄存器压栈</text><text x="470" y="292" font-size="14" style="fill:var(--r-contrast)">出门再弹栈，白白读写了栈</text><rect x="20" y="332" width="136" height="114" rx="8" style="fill:var(--marker);stroke:var(--accent);stroke-width:2"/><text x="32" y="366" font-size="15" font-weight="bold" style="fill:var(--ink)">拆成两半</text><text x="32" y="390" font-size="14" style="fill:var(--ink)">t 组：草稿区</text><text x="32" y="414" font-size="14" style="fill:var(--ink)">s 组：原样区</text><rect x="172" y="338" width="234" height="102" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:2"/><text x="184" y="362" font-size="15" font-weight="bold" style="fill:var(--ink)">Caller（按寿命挑寄存器）</text><text x="184" y="388" font-size="14" style="fill:var(--ink)">把长命变量 i 放进 s0</text><text x="184" y="414" font-size="14" font-weight="bold" style="fill:var(--ok)">信任约定，调用前 0 次压栈</text><line x1="406" y1="389" x2="454" y2="389" marker-end="url(#arr-a)" style="stroke:var(--accent);stroke-width:2"/><text x="430" y="380" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--accent)">调用</text><rect x="458" y="338" width="242" height="102" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:2"/><text x="470" y="362" font-size="15" font-weight="bold" style="fill:var(--ink)">Callee（优先用 t 组草稿）</text><text x="470" y="388" font-size="14" style="fill:var(--ink)">只用 t0 和 t1 算完，不碰 s0</text><text x="470" y="414" font-size="14" font-weight="bold" style="fill:var(--ok)">没动 s 组，进出门 0 次压栈</text></svg>
<!-- vl-svg-end -->
