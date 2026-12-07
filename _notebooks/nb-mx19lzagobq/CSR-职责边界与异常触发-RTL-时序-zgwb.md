---
id: nmx5hrn12zgwb
title: CSR 职责边界与异常触发 RTL 时序
summary: 界定 CSR 硬件控制边界，理清 MEM 阶段缺页异常从组合逻辑准备到时钟沿原子锁存的 RTL 时序。
tags: [RISC-V, CSR, Exception, Pipeline RTL]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx5h6kk2wit7
sourceThread: mx57abouuvo6
createdAt: "2026-12-02T02:13:21.110Z"
updatedAt: "2026-12-02T02:13:21.110Z"
---

## 核心定位

- **CSR（Control and Status Registers，控制与状态寄存器）**是 OS 配置硬件行为的「开关」与硬件向 OS 汇报状态的「仪表盘」，与专供程序做业务运算的通用寄存器（GPR `x0–x31`）划清边界。
- 异常（Exception）的硬件触发本质是**单周期原子上下文切换**：在当前拍用组合逻辑备齐所有新值，在下一个时钟上升沿同时更新 `PC`、CSR 与特权级，消除中间撕裂状态。

## 结构骨架

### 1. CSR 四大核心家族（+ 内部特权级位）

| 家族 | 代表寄存器 | 核心职责 |
| :--- | :--- | :--- |
| **Exception（异常现场）** | `sepc`, `scause`, `stval`, `stvec` | 记录出错指令、原因、出错虚拟地址及 OS Trap Handler 入口 |
| **Virtual Memory（虚存配置）** | `satp` | 告知 MMU 根页表基址及是否开启分页 |
| **Status & Interrupt（状态与中断）** | `sstatus`, `sie`, `sip` | 全局中断使能、备份旧特权级 `SPP`、外设中断掩码与挂起状态 |
| **Counters（时钟与性能计数）** | `cycle`, `instret`, `time` | 统计时钟周期、退休指令数（$\text{IPC} = \text{instret} / \text{cycle}$）与实时时钟 |

> **注**：**Privilege Mode（特权级）**通常是 CPU 内部隐藏状态位（由硬件维护并在 Trap 时备份至 `sstatus.SPP`），用于界定当前代码能否执行特权指令或访问受保护 CSR。

### 2. MEM 阶段缺页异常（Page Fault）RTL 时序链

- **Cycle N 内部（沿后 → 沿前，纯组合逻辑准备）**：
  1. `EX/MEM` 流水线寄存器输出访存虚拟地址（VA）送入 **Data MMU**。
  2. MMU 判定缺页，拉高 `exc_valid`。
  3. `exc_valid` 经纯组合逻辑穿过 **Trap Control**，在上升沿前摆好所有 `D` 端输入：`Next-PC MUX` 选通 `stvec`、拉高对应级 `flush`（给流水线寄存器喂 `0`）、拉高 `csr_we` 并备好 `sepc` / `scause` / `stval` 及新 Privilege Mode 的待写入值。
  4. **此时所有寄存器仍保持旧值，尚未写入**。
- **Cycle N+1 上升沿瞬间（时序逻辑原子锁存）**：
  - `PC`（跳至 `stvec`）、被冲刷的流水线寄存器（如 `IF/ID` 清零）、`sepc` / `scause` / `stval` 与 Privilege Mode 在**同一上升沿同时翻转生效**。

## 关键权衡（Tradeoffs）

MMU 触发 `exc_valid` 的时机取决于缺页路径：

| 触发场景 | 硬件路径 | 流水线行为与延迟 |
| :--- | :--- | :--- |
| **TLB Hit + 权限越权**（如写只读页） | D-TLB 与 Permission Checker 组合/单周期查找 | **当拍（Cycle N）**直接拉高 `exc_valid`，零额外停顿 |
| **TLB Miss**（TLB 无表项） | 先拉高 `stall` 冻结流水线 → 派 **Hardware Page Table Walker** 查主存多级页表 | 停顿数十拍；仅当查得 PTE `Valid = 0` 确认真缺页时，在**解冻前最后那一拍**拉高 `exc_valid`，随后进入相同的组合准备与沿上锁存流程 |

## 避坑与边界

1. **异常触发拍不写 `stvec`，只读 `stvec`**：`stvec` 是 OS 开机时预先配置的 Trap Handler 入口地址，出事那一拍只是将其读出送入 `Next-PC MUX`；真正被写入更新的是 `sepc`、`scause`、`stval` 和 Privilege Mode。
2. **`sepc` 与 `stval` 职责完全不重复**：
   - `sepc` 存**出错指令的地址**（代码区 PC，如 `0x1008` 处的 `lw a0, 0(sp)`），供 `sret` 返回重跑。
   - `stval` 存**该指令试图访问的出错数据地址**（如 `sp` 算出的 `0x7FFF_F000`）。它必须存**虚拟地址（VA）**，因为缺页时页表中尚无有效物理地址，OS 需凭此 VA 定位页表项并分配物理页。
3. **分清「沿前备数」与「沿上生效」**：`flush`、`csr_we` 和新值都是在 Cycle N 沿前靠组合逻辑拉起并稳定在寄存器 `D` 端，直到 Cycle N+1 上升沿才真正写入生效，不存在同一拍内「先改特权级、再改 PC」的先后撕裂。

## 10 秒自测

1. 若一条 `sw` 指令在 MEM 阶段因 **TLB Miss** 最终触发缺页异常，`sepc` 和 `stval` 分别记录什么？`exc_valid` 是在哪一拍拉高的？

<details><summary>点击核对要点</summary>

- `sepc` 记录这条 `sw` 指令本身的 PC（指令地址）；`stval` 记录 `sw` 试图写入的目标**虚拟地址**。
- `exc_valid` **不是**在刚发现 TLB Miss 的那一拍拉高：MMU 先拉高 `stall` 冻住流水线并由 Hardware Page Table Walker 查主存页表，确认 PTE `Valid = 0` 后，才在**解冻前的最后那一拍**拉高 `exc_valid`，并在下一个时钟上升沿原子更新 `PC`、CSR 与 Privilege Mode。

</details>

2. 为什么缺页那一拍 `stvec` 的写使能不需要拉高？

<details><summary>点击核对要点</summary>

- `stvec` 存放的是 OS 预先写好的 Trap Handler 入口地址，异常发生时硬件只需**读取**它并经由 `Next-PC MUX` 送给 `PC` 寄存器的 `D` 端，不需要改写 `stvec` 本身。

</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 432" xmlns="http://www.w3.org/2000/svg"><rect x="192" y="34" width="148" height="362" style="fill:var(--paper);opacity:0.5"/><rect x="340" y="34" width="184" height="362" style="fill:var(--marker);opacity:0.22"/><rect x="524" y="34" width="182" height="362" style="fill:var(--accent-soft);opacity:0.35"/><text x="266" y="24" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ink-2)">Cycle N-1（正常）</text><text x="432" y="24" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--r-causes)">Cycle N（沿前组合就位）</text><text x="615" y="24" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--accent)">Cycle N+1（沿后全部生效）</text><line x1="340" y1="34" x2="340" y2="396" stroke-width="1.4" stroke-dasharray="4 4" style="stroke:var(--ink-3)"/><line x1="524" y1="34" x2="524" y2="396" stroke-width="2.2" stroke-dasharray="5 3" style="stroke:var(--r-contrast)"/><text x="182" y="64" text-anchor="end" font-size="13.5" font-weight="bold" style="fill:var(--ink)">CLK（时钟）</text><path d="M 192 70 L 192 48 L 266 48 L 266 70 L 340 70 L 340 48 L 432 48 L 432 70 L 524 70 L 524 48 L 615 48 L 615 70 L 706 70" fill="none" stroke-width="2" style="stroke:var(--ink)"/><polygon points="336,60 340,51 344,60" style="fill:var(--ink-2)"/><polygon points="520,60 524,51 528,60" style="fill:var(--r-contrast)"/><text x="182" y="107" text-anchor="end" font-size="13.5" font-weight="bold" style="fill:var(--ink)">MEM 阶段指令</text><polygon points="192,102 198,90 334,90 340,102 334,114 198,114" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="266" y="107" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">前一条正常指令</text><polygon points="340,102 346,90 518,90 524,102 518,114 346,114" style="fill:var(--marker);stroke:var(--r-contrast);stroke-width:1.6"/><text x="432" y="107" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">lw (0x1008) 查 MMU 缺页</text><polygon points="524,102 530,90 700,90 706,102 700,114 530,114" style="fill:var(--code-bg);stroke:var(--ink-3)"/><text x="615" y="107" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">NOP 气泡（已被 Flush）</text><text x="182" y="147" text-anchor="end" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">exc_valid / flush</text><text x="182" y="161" text-anchor="end" font-size="11.5" style="fill:var(--ink-3)">纯组合逻辑信号</text><path d="M 192 158 L 382 158 L 386 136 L 524 136 L 528 158 L 706 158" fill="none" stroke-width="2.4" style="stroke:var(--r-contrast)"/><text x="455" y="152" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-contrast)">1（沿前拉高就位）</text><text x="266" y="152" text-anchor="middle" font-size="12" style="fill:var(--ink-3)">0</text><text x="615" y="152" text-anchor="middle" font-size="12" style="fill:var(--ink-3)">0</text><text x="182" y="191" text-anchor="end" font-size="13" font-weight="bold" style="fill:var(--accent)">Next-PC MUX 输出</text><text x="182" y="205" text-anchor="end" font-size="11.5" style="fill:var(--ink-3)">PC 触发器的 D 端</text><polygon points="192,194 198,182 334,182 340,194 334,206 198,206" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="266" y="199" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">0x1010 (PC+4)</text><polygon points="340,194 345,182 387,182 392,194 387,206 345,206" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="366" y="199" text-anchor="middle" font-size="11.5" style="fill:var(--ink-3)">1014</text><polygon points="392,194 397,182 518,182 524,194 518,206 397,206" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><text x="458" y="199" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--accent)">stvec（沿前就位）</text><polygon points="524,194 530,182 700,182 706,194 700,206 530,206" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="615" y="199" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">stvec + 4</text><text x="182" y="237" text-anchor="end" font-size="13.5" font-weight="bold" style="fill:var(--ink)">PC 寄存器</text><text x="182" y="251" text-anchor="end" font-size="11.5" style="fill:var(--ink-3)">时钟沿锁存</text><polygon points="192,240 198,228 334,228 340,240 334,252 198,252" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="266" y="245" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">0x100C</text><polygon points="340,240 346,228 518,228 524,240 518,252 346,252" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="432" y="245" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">0x1010（沿前仍是旧值）</text><polygon points="524,240 530,228 700,228 706,240 700,252 530,252" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:2"/><text x="615" y="245" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--accent)">stvec（取 OS 首条指令）</text><text x="182" y="287" text-anchor="end" font-size="13" font-weight="bold" style="fill:var(--ink)">IF/ID 等流水线 Reg</text><polygon points="192,286 198,274 334,274 340,286 334,298 198,298" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="266" y="291" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">年轻指令 A</text><polygon points="340,286 346,274 518,274 524,286 518,298 346,298" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="432" y="291" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">年轻指令 B（沿前未清）</text><polygon points="524,286 530,274 700,274 706,286 700,298 530,298" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.8"/><text x="615" y="291" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--r-causes)">NOP 气泡（Flush 生效）</text><text x="182" y="333" text-anchor="end" font-size="13" font-weight="bold" style="fill:var(--ink)">sepc / scause / stval</text><polygon points="192,332 198,320 518,320 524,332 518,344 198,344" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="358" y="337" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">旧值（沿前仅在 D 端备好新值，尚未写入）</text><polygon points="524,332 530,320 700,320 706,332 700,344 530,344" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><text x="615" y="337" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--accent)">1008 / 13 / 7FFF_F000</text><text x="182" y="379" text-anchor="end" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Privilege Mode</text><polygon points="192,378 198,366 518,366 524,378 518,390 198,390" style="fill:var(--sheet);stroke:var(--ink-3)"/><text x="358" y="383" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">User Mode (0)</text><polygon points="524,378 530,366 700,366 706,378 700,390 530,390" style="fill:var(--sheet);stroke:var(--ok);stroke-width:2"/><text x="615" y="383" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">Supervisor Mode (1)</text><text x="524" y="416" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">▲ 关键上升沿（Cycle N+1）：所有触发器在同一瞬间原子锁存，彻底切入 OS 内核态</text></svg>
<!-- vl-svg-end -->
