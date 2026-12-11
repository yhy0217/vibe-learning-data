---
id: nmxiti06rerqd
title: jalr 与 Return Address Stack（返回地址栈）
summary: 返回地址运行时才确定，用 jalr 取自寄存器跳转；BTB 预测不准，所以用 RAS 以 LIFO 方式预测返回目标。
tags: [RISC-V, 分支预测, jalr, RAS, BTB]
sourceTopic: mxgtzruhcj4
sourceTitle: "Unit 5: pipeline"
sourceQa: mxitgf3o6c2c
sourceThread: mxitbxgbppt9
sourceSelection: "为什么返回要用 jalr： PC-relative 的偏移量在编译时就固定了，而函数返回要回到「谁调用我就回谁那里」。同一个函数可能被几十处调用，返回地址是运行时才知道的，所以调用时 jal 把 PC+4 存进 ra 寄存器，返回时用 jalr x0, 0(ra)（常写成 ret）。目标取自寄存器，才能每次不同。\njalr 的 rs1 + imm 不是在和 PC-relative 比好用，它们解决的是不同问题：目标固定用 PC-relative，目标运行时才定用寄存器。jalr 还用于函数指针和 switch 跳转表。"
createdAt: "2026-12-11T10:02:47.284Z"
updatedAt: "2026-12-11T10:02:47.284Z"
---

## 核心定位
函数返回的目标地址**运行时才知道**（同一函数可被几十处调用），PC-relative 在编译期固定偏移，做不到。解法是 `jalr`（目标取自寄存器），再配合 **RAS（Return Address Stack，返回地址栈）** 在流水线前端预测返回目标。

## 结构骨架
- **Direct target（直接目标）** -> PC-relative：`target = PC + imm`，写死在指令里。RISC-V 中是 `beq/bne` 等条件分支和 `jal`。
- **Indirect target（间接目标）** -> 目标取自寄存器：`target = rs1 + imm`，即 `jalr`。
- **调用 / 返回流程**
  - 调用：`jal ra, func`，把 `PC+4` 存入 `ra`。
  - 返回：`jalr x0, 0(ra)`，常写成 `ret`，目标取自 `ra`，每次可不同。
- **jalr 的其他用途**：函数指针、`switch` 跳转表。
- **RAS 工作方式**
  - 调用与返回成对嵌套，最近一次调用最先返回，天然是 LIFO（后进先出）。
  - 遇到 call -> push 返回地址（`PC+4`）。
  - 遇到 return -> pop 栈顶作为预测目标。
  - 用 **预解码位（pre-decode bits）** 先筛出 call / return，只有这两类才动栈。

## 关键权衡（Tradeoffs）
| 目标类型 | 适合的预测器 | 原因 |
|---|---|---|
| 目标固定（`beq`、`jal`） | BTB（Branch Target Buffer） | 上次去哪，这次还去哪 |
| 返回（`ret`） | RAS | 目标随调用点变化，但符合 LIFO |
| 其他间接跳转（函数指针等） | 需另外的间接预测手段 | 目标取自寄存器且不一定成栈结构 |

- PC-relative 与 `jalr` 不是谁更好用，而是解决不同问题：目标编译期固定用前者，运行时才定用后者。

## 避坑与边界
1. **别拿 `jalr` 和 PC-relative 比好用**：二者场景不同，`rs1 + imm` 的价值在于目标可变。
2. **BTB 对 `ret` 无效**：BTB 记的是上次的跳转目标，同一条 `ret` 每次从不同处返回，旧答案不对。
3. **不能每条指令都查 RAS**：普通指令会乱压乱弹，必须先用预解码位识别 call / return。
4. 「间接目标是否只有 `jalr`」：在本课件指令集里，目标取自寄存器的跳转是 `jalr`；未逐页核对课件原文，请以原页为准。

## 10 秒自测
1. 为什么函数返回不能用 PC-relative？
<details><summary>点击核对要点</summary>偏移量编译期固定，而返回地址取决于运行时由谁调用；所以调用时 `jal` 把 `PC+4` 存入 `ra`，返回用 `jalr` 从寄存器取目标。</details>
2. 为什么 `ret` 用 RAS 而不是 BTB 预测？
<details><summary>点击核对要点</summary>BTB 只记上次目标，而同一条 `ret` 每次返回处不同；调用与返回嵌套成 LIFO，RAS 在 call 时 push、return 时 pop 栈顶，嵌套多深都对得上。</details>
