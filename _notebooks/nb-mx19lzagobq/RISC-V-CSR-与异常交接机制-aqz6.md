---
id: nmxjzzrrtaqz6
title: RISC-V CSR 与异常交接机制
summary: 独立于通用寄存器的特权系统寄存器组，负责在异常与中断时让硬件与 OS 安全交接现场和特权级。
tags: [RISC-V, CSR, "Exception & Interrupt", Privileged ISA]
sourceTopic: mxjyolq0rko
sourceTitle: 流水线中的中断与异常处理
sourceQa: mxjzvc00cdkq
sourceThread: mxjz1zjdb9rp
createdAt: "2026-12-12T05:52:20.057Z"
updatedAt: "2026-12-12T05:52:20.057Z"
---

## 核心定位

当 CPU 流水线遇到 **Exception（同步异常）** 或 **Interrupt（异步中断）** 时，硬件不能随便覆盖用户程序正在用的通用寄存器（GPRs，`x0`~`x31`），又必须把“在哪出的事、为什么出事、跳去哪处理”可靠地交给 OS。

**CSR（Control and Status Registers，控制与状态寄存器）** 就是独立于通用寄存器之外的特权系统寄存器组（早期 MIPS 架构中对应 **CP0**），专门充当**硬件与 OS 之间的安全交接窗口**。

## 结构骨架

### 1. 核心 CSR 角色对照（课件简称 ↔ RISC-V 实名）

| 课件简称 | RISC-V CSR（M 态 / S 态） | 谁写 / 谁读 | 核心作用 |
| :--- | :--- | :--- | :--- |
| **EPC** | `mepc` / `sepc` | 硬件写 / OS 读改 | 存被打断指令的 PC，返回时靠它接回原程序 |
| **Cause** | `mcause` / `scause` | 硬件写 / OS 读 | 存具体原因码：最高位区分 **Asynchronous Interrupt** 与 **Synchronous Exception**，低位存编号 |
| **Handler 入口** | `mtvec` / `stvec` | OS 预填 / 硬件读 | 存 Trap 处理程序入口地址，出事时硬件直接切 PC 跳过去 |
| **状态与开关** | `mstatus` / `sstatus` | 硬件与 OS 共管 | 记录并切换特权级（Privilege Mode）、控制全局中断开关 |
| **附加坏值** | `mtval` / `stval` | 硬件写 / OS 读 | 补记出错的访存坏地址或非法指令本身，辅助 OS 定位 |

### 2. 硬件与 OS 的三步交接流

- **Stage 1：Trap 触发（硬件自动完成）**
  - 存现场坐标：把被打断指令地址写入 `mepc` / `sepc`。
  - 记案发现场：把原因码写入 `mcause` / `scause`，补充信息写入 `mtval` / `stval`。
  - 切态并跳转：更新 `mstatus` / `sstatus` 切入特权态，把 PC 直接切到 `mtvec` / `stvec` 指向的入口。
- **Stage 2：Trap 处理（OS 软件执行）**
  - OS 在内核态用专用指令 `csrr` / `csrw` 读取 `mcause` 等寄存器，判断是中断还是异常，再分发给对应处理例程。
- **Stage 3：Trap 返回（特权返回指令）**
  - OS 处理完毕后执行 `mret` / `sret`，硬件恢复原特权级并把 `mepc` / `sepc` 的地址写回 PC，无缝继续执行原程序。

## 关键权衡（Tradeoffs）

| 对比维度 | 独立 CSR + 专用指令（RISC-V 方案） | 复用通用寄存器（GPRs） |
| :--- | :--- | :--- |
| **现场保护与隔离** | 不破坏用户态 `x0`~`x31` 数据，天然支持特权级访问隔离 | 异常触发瞬间即冲掉用户数据，难以做安全隔离 |
| **硬件与 ISA 开销** | 需额外维护特权寄存器组及 `csrr`/`csrw`、`mret`/`sret` 指令 | 省硬件和指令编码，但软件几乎无法可靠恢复现场 |

## 避坑与边界

- **用户态碰不到 CSR**：普通用户程序无权直接读写特权 CSR；只有硬件触发 Trap 切进内核态（Supervisor / Machine）后，OS 才能用 `csrr` / `csrw` 操作它们。
- **课件简称 vs 真实前缀**：课件常泛称 `EPC`、`Cause`，在 RISC-V 里按特权级分前缀——Machine 态用 `m*`（`mepc`、`mcause`、`mtvec`），Supervisor 态用 `s*`（`sepc`、`scause`、`stvec`）；若对照 MIPS 教材，它对应的就是 **CP0** 系统控制寄存器，本质完全一致。
- **区分中断和异常看 `mcause` 最高位**：不要只盯低位编号，`mcause` 最高位直接决定了这是外部打断的 **Asynchronous Interrupt**，还是当前指令自己惹出的 **Synchronous Exception**。

## 10 秒自测

1. 为什么硬件在出事时不直接把出错 PC 和原因塞进 `x1`、`x2` 这些通用寄存器，而要单开一套 CSR？
2. OS 处理完异常后，靠什么指令、从哪个 CSR 把原程序接回去？

<details><summary>点击核对要点</summary>

1. **保护用户现场 + 权限隔离**：异常可能随时发生，通用寄存器里存着用户程序正在算的数据，直接覆写会破坏现场；独立 CSR 既不污染 GPRs，又能用硬件锁死权限，不让用户态随便乱改。
2. 靠特权返回指令 **`mret` / `sret`**，硬件会自动把 **`mepc` / `sepc`** 里存的地址恢复回 PC，并切回原来的特权级。

</details>
