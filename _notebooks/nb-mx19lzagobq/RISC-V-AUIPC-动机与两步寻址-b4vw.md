---
id: nmxbfib3ub4vw
title: RISC-V AUIPC 动机与两步寻址
summary: AUIPC 同时解决 32 位定长指令立即数过短与 PIC 相对寻址需求，配合 I-type 实现全域跳转与访存。
tags: [RISC-V, AUIPC, PC-Relative, PIC]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mxbfci0mn534
sourceThread: mxb82y1qqczf
createdAt: "2026-12-06T05:56:43.578Z"
updatedAt: "2026-12-06T05:56:43.578Z"
---

## 核心定位

`AUIPC`（Add Upper Immediate to PC）同时解决 RV32I **Fixed-Length 32-bit Instruction（32 位定长指令）**中「单条指令立即数位宽不够」与「**PIC（Position-Independent Code，位置无关代码）**不能写死绝对地址」两条正交瓶颈。本质是计算 `rd = PC + (hi20 << 12)`，为后续 12 位偏移提供 PC 相对基址。

## 结构骨架

- **两条正交约束（决定为何需要 AUIPC）**
  - **位宽约束（够不够得着）→ 引入 U-type（Upper Immediate，高位立即数）**：`addi` / `lw` / `jalr`（I-type）仅 12 位有符号立即数（$\pm 2\text{ KB}$），`jal`（J-type）仅 20 位（$\pm 1\text{ MB}$），无法覆盖 32 位（4 GB）空间，必须拆成「高 20 位 + 低 12 位」两步拼接。
  - **重定位约束（以谁为起点）→ 在 `LUI` 之外增设 `AUIPC`**：OS 的 **ASLR** 与共享库要求 **PC-relative Addressing（PC 相对寻址）**，因此将高位立即数的加法起点从 `0`（`LUI`）换成 `PC`（`AUIPC`）。
- **三种经典两步组合技（Pseudo-instruction 伪指令展开）**
  - **远距离函数调用（`call symbol`）**：`auipc ra, hi20` -> `jalr ra, lo12(ra)`（突破 `jal` 的 $\pm 1\text{ MB}$ 限制）。
  - **取全局变量地址（`la rd, symbol`）**：`auipc rd, hi20` -> `addi rd, rd, lo12`。
  - **直接读全局变量（`lw rd, symbol`）**：`auipc rd, hi20` -> `lw rd, lo12(rd)`（补齐 `lw` 不能直接以 `PC` 为基址的短板）。

## 关键权衡（Tradeoffs）

| 方案 | 指令数 | 寻址范围 | 寻址基准 | 适用场景与局限 |
| :--- | :--- | :--- | :--- | :--- |
| `jal`（J-type） | 1 条 | $\pm 1\text{ MB}$ | `PC`（相对） | 近距离跳转最紧凑，但覆盖有限且不能用于数据访存 |
| `LUI` + I-type | 2 条 | 4 GB 全空间 | `0`（绝对） | 拼装 32 位常数或绝对地址，不兼容 PIC / ASLR |
| `AUIPC` + I-type | 2 条 | 32 位相对全空间 | `PC`（相对） | 多花 1 条指令，换取全域 PIC 跳转与数据访问 |

## 避坑与边界

- **把两条正交原因混为一谈**：「立即数太短」只推导出需要 U-type 指令；「以 `PC` 而非 `0` 为起点」才是引入 `AUIPC`（而非只用 `LUI`）的原因。
- **误以为 `lw` 可直接 PC 相对访存**：`lw` 只能以通用寄存器为基址、不能直接加 `PC`，因此 PIC 下读取全局数据必须先用 `AUIPC` 将 PC 相对基址算入寄存器。
- **忽略低 12 位的 Sign Extension（符号扩展）**：I-type 的 `lo12` 范围是 $[-2048, +2047]$。当偏移量低 12 位的第 11 位（最高位）为 `1` 时，硬件会将其当作负数相减；汇编器/链接器会自动把 `AUIPC`（或 `LUI`）的 `hi20` 提前 `+ 1`（先多加 $2^{12} = 4096$ 再减回），手算编码时极易漏加。

## 10 秒自测

1. 既然 `jal` 已经自带 PC 相对寻址，为什么远距离调用和读全局变量还需要 `AUIPC` 组合？
<details><summary>点击核对要点</summary>`jal` 只有 20 位立即数，最多跳 ±1 MB，超距跳转需 `AUIPC + jalr`；而 `lw` 只能用通用寄存器做基址、不能直接加 `PC`，读全局数据需 `AUIPC + lw`。</details>

2. 目标偏移量的低 12 位最高位为 `1` 时，汇编器为什么要给 `AUIPC` 的 `hi20` 提前加 1？
<details><summary>点击核对要点</summary>后续 I-type 指令会对 `lo12` 做有符号扩展，第 11 位为 `1` 会被当成负数多减去 4096；`hi20 + 1` 提前加上 4096 刚好抵消误差。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 410" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink-2)"/></marker><marker id="arr-hl" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--accent)"/></marker></defs><rect x="20" y="16" width="325" height="146" rx="10" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.5"/><text x="36" y="44" font-size="16" font-weight="bold" style="fill:var(--ink)">约束一：32 位定长指令位宽不够</text><text x="36" y="72" font-size="13.5" style="fill:var(--ink-2)">I-type（addi、lw、jalr）只有 12 位立即数</text><text x="36" y="94" font-size="13.5" style="fill:var(--ink-2)">最多偏移 ±2 KB；J-type（jal）最多跳 ±1 MB</text><text x="36" y="118" font-size="13.5" style="fill:var(--ink)">单条指令够不到 4 GB 地址空间，必须用</text><text x="36" y="140" font-size="13.5" font-weight="bold" style="fill:var(--accent)">U-type 把地址拆成高 20 位和低 12 位来拼</text><rect x="375" y="16" width="325" height="146" rx="10" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.5"/><text x="391" y="44" font-size="16" font-weight="bold" style="fill:var(--ink)">约束二：ASLR 与共享库要求位置无关</text><text x="391" y="72" font-size="13.5" style="fill:var(--ink-2)">操作系统会随机搬动程序或共享同一份代码</text><text x="391" y="94" font-size="13.5" style="fill:var(--ink-2)">机器码里不能写死绝对地址（需要 PIC）</text><text x="391" y="118" font-size="13.5" style="fill:var(--ink)">寻址必须以当前 PC 为起点算相对距离</text><text x="391" y="140" font-size="13.5" font-weight="bold" style="fill:var(--accent)">即采用 PC-relative Addressing</text><line x1="182" y1="162" x2="182" y2="234" style="stroke:var(--ink-2);stroke-width:2" marker-end="url(#arr)"/><text x="170" y="203" text-anchor="end" font-size="13" style="fill:var(--ink-2)">只解位宽，起点固定为 0</text><line x1="268" y1="162" x2="452" y2="234" style="stroke:var(--accent);stroke-width:2.2" marker-end="url(#arr-hl)"/><rect x="296" y="186" width="128" height="24" rx="6" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1"/><text x="360" y="202" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--accent)">两条约束同时满足</text><line x1="538" y1="162" x2="538" y2="234" style="stroke:var(--accent);stroke-width:2.2" marker-end="url(#arr-hl)"/><text x="550" y="203" font-size="13" font-weight="bold" style="fill:var(--accent)">把起点换成 PC</text><rect x="20" y="242" width="315" height="150" rx="10" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.5"/><text x="36" y="270" font-size="16" font-weight="bold" style="fill:var(--ink)">LUI（Load Upper Immediate）</text><text x="36" y="295" font-size="14" style="fill:var(--ink-2)">把高 20 位直接放在 0 之上（绝对基准）</text><text x="36" y="322" font-size="13.5" style="fill:var(--ink)">再配一条 addi、lw 或 jalr 补上低 12 位</text><text x="36" y="344" font-size="13.5" style="fill:var(--ink-2)">用途：拼出 32 位大常数或绝对地址</text><text x="36" y="366" font-size="13.5" style="fill:var(--r-contrast)">局限：地址写死，无法支持 ASLR 和 PIC</text><rect x="365" y="242" width="335" height="150" rx="10" style="fill:var(--accent-soft);stroke:var(--marker);stroke-width:2.5"/><text x="381" y="270" font-size="16" font-weight="bold" style="fill:var(--ink)">AUIPC（Add Upper Imm to PC）</text><text x="381" y="295" font-size="14" font-weight="bold" style="fill:var(--accent)">把高 20 位加到当前 PC 之上（相对基准）</text><text x="381" y="322" font-size="13.5" style="fill:var(--ink)">再配一条 addi、lw 或 jalr 补上低 12 位</text><text x="381" y="344" font-size="13.5" style="fill:var(--ink)">用途：覆盖整个 4 GB 的 PC 相对寻址</text><text x="381" y="366" font-size="13.5" font-weight="bold" style="fill:var(--ok)">优势：既够得着任意远，又能随处搬家</text></svg>
<!-- vl-svg-end -->
