---
id: nmx4dm68qqgi6
title: Modified Harvard：指令数据存储
summary: 现代 CPU 采用 L1 分离、L2/L3 与主存统一的改进型哈佛架构，兼顾流水线同周期无冲突访存与大容量空间灵活共用。
tags: [Modified Harvard, Cache, Memory Hierarchy, Virtual Memory]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx4dkqjbl0e9
sourceThread: mx3xo80exa51
createdAt: "2026-12-01T07:29:21.434Z"
updatedAt: "2026-12-01T07:29:21.434Z"
---

## 核心定位

现代通用 CPU 需要在**流水线吞吐（避免取指与访存抢端口）**和**大容量存储利用率（灵活加载程序）**之间取得平衡。核心解法是 **Modified Harvard Architecture（改进型哈佛架构）**：贴近核心的 L1 物理分离，下层 L2/L3 与主存统一共用。

## 结构骨架

- **L1 Cache（Split Cache，分离缓存）**：拆分为 **L1 I-Cache（指令缓存）** 与 **L1 D-Cache（数据缓存）**
  - 机制：让 CPU 流水线在**同一时钟周期**并行完成取指（IF）与数据读写（MEM），消除结构冒险（端口争抢）。
- **L2 / L3 Cache（Unified Cache，统一缓存）**：指令与数据混合存放
  - 机制：按需动态分配较大容量，避免一侧爆满而另一侧闲置浪费。
- **Main Memory（DRAM 主存）**：遵循 **Von Neumann Architecture（冯·诺依曼 / 存储程序架构）**
  - 物理层面：在 1T1C 电容眼里，指令与数据无任何物理区别，均是连续地址空间中的二进制位。
  - 运行机制：OS 将可执行文件像普通数据一样读入主存，再令 **PC（Program Counter，程序计数器）** 跳转执行。
- **逻辑隔离（Page Table 页表权限位）**：以 4 KB 页为单位施加 `R / W / X` 硬件围栏
  - `.text` 代码段：`R + X`（只读可执行，禁止篡改运行中指令）。
  - `.data` / Heap / Stack：`R + W`（不可执行，即 **NX / DEP** 保护，防注入代码执行）。

## 关键权衡（Tradeoffs）

| 架构方案 | 存储与总线组织 | 核心优势 | 核心局限 / 典型场景 |
| :--- | :--- | :--- | :--- |
| **Von Neumann（纯冯·诺依曼）** | 指令与数据全程共用同一存储与总线 | 空间灵活、可动态加载任意程序 | 取指与访存争抢带宽（冯·诺依曼瓶颈） |
| **Pure Harvard（纯哈佛）** | 物理上彻底分为独立芯片/总线（如 Flash + SRAM） | 电路简单、取指与数据访问无冲突 | 容量无法互通、难动态加载新程序（常见于 AVR 单片机、DSP） |
| **Modified Harvard（改进型哈佛）** | L1 分离 + L2/L3 与主存统一 | 兼顾流水线无冲突吞吐与主存灵活共用 | 需维护 L1 I/D 一致性（现代通用 CPU 主流） |

## 避坑与边界

- **误区 1：以为指令和数据在整条存储层次里都是分开存的**。实际上**只有 L1 Cache 分开**；L2、L3 和主存 DRAM 通常是统一的，隔离靠的是页表权限位而非物理分家。
- **误区 2：以为物理上混存就会把数据当指令执行**。硬件 MMU 与 OS 通过页表 `R / W / X` 位（尤其是数据页的 **NX / DEP**）强制拦截非法跳转执行，直接触发异常终止进程。
- **边界场景：JIT（即时编译）与 I-Cache 一致性**。JVM / JS 引擎动态生成机器码时，先以普通数据 `store` 进 **L1 D-Cache**，再由 **L1 I-Cache** 取指执行。因 L1 I/D 分离，需显式同步——如 RISC-V 的 `fence.i` 指令，先刷出新写数据再清空旧 I-Cache。

## 10 秒自测

1. **为什么 L1 Cache 要拆成 I-Cache 和 D-Cache，而 L2/L3 与主存却合在一起？**
<details><summary>点击核对要点</summary>
L1 分开是为了让流水线在同一时钟周期同时取指和读写数据，避免端口冲突；L2/L3 与主存统一是为了灵活共享大容量空间、减少浪费，并允许 OS 像读写普通数据一样把程序加载进内存运行。
</details>

2. **在统一主存中，如何防止栈/数组里的恶意数据被 CPU 当作指令执行？JIT 动态生成代码时又会遇到什么硬件问题？**
<details><summary>点击核对要点</summary>
防误执行靠页表权限位（数据段设为 R+W、无 X，即 NX/DEP 保护，跳转即触发异常）；JIT 用 store 写入的是 L1 D-Cache，需执行类似 RISC-V <code>fence.i</code> 的指令刷新数据并清空旧 L1 I-Cache，才能保证取到最新生成的机器码。
</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 344" xmlns="http://www.w3.org/2000/svg"><defs><marker id="hB" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M0,1 L9,5 L0,9 Z" style="fill:var(--accent)"/></marker><marker id="hO" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M0,1 L9,5 L0,9 Z" style="fill:var(--r-causes)"/></marker><marker id="hK" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M0,1 L9,5 L0,9 Z" style="fill:var(--ink-2)"/></marker></defs><rect x="56" y="12" width="246" height="44" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="179" y="39" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">流水线 Fetch 阶段（取指令）</text><rect x="418" y="12" width="246" height="44" rx="8" style="fill:var(--paper);stroke:var(--r-causes);stroke-width:1.5"/><text x="541" y="39" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">流水线 MEM 阶段（load / store）</text><text x="360" y="39" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ok)">同一拍并行</text><line x1="179" y1="56" x2="179" y2="86" stroke-width="2.5" marker-end="url(#hB)" style="stroke:var(--accent)"/><line x1="541" y1="56" x2="541" y2="86" stroke-width="2.5" marker-end="url(#hO)" style="stroke:var(--r-causes)"/><rect x="56" y="92" width="246" height="68" rx="10" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><text x="179" y="118" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">L1 I-Cache（指令缓存）</text><text x="179" y="142" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">只存指令副本，专供取指</text><rect x="418" y="92" width="246" height="68" rx="10" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.8"/><text x="541" y="118" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">L1 D-Cache（数据缓存）</text><text x="541" y="142" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">只存数据副本，专供访存</text><text x="360" y="120" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">L1 分开</text><text x="360" y="142" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">不抢端口</text><line x1="179" y1="160" x2="179" y2="186" stroke-width="2" marker-end="url(#hK)" style="stroke:var(--ink-2)"/><line x1="541" y1="160" x2="541" y2="186" stroke-width="2" marker-end="url(#hK)" style="stroke:var(--ink-2)"/><rect x="56" y="192" width="608" height="52" rx="10" style="fill:var(--paper);stroke:var(--accent);stroke-width:1.5"/><text x="360" y="214" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">L2 / L3 Unified Cache（统一缓存 · SRAM）</text><text x="360" y="235" text-anchor="middle" font-size="14" style="fill:var(--ink-2)">指令和数据混在一起存，按需动态共用容量，不浪费空间</text><line x1="360" y1="244" x2="360" y2="264" stroke-width="2.5" marker-end="url(#hK)" style="stroke:var(--ink-2)"/><rect x="56" y="270" width="608" height="64" rx="10" style="fill:var(--paper);stroke:var(--r-causes);stroke-width:1.5"/><text x="72" y="292" font-size="14" font-weight="bold" style="fill:var(--ink)">Main Memory 主存 DRAM（统一连续地址空间，冯·诺依曼架构）</text><rect x="72" y="300" width="232" height="26" rx="4" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.2"/><text x="188" y="318" text-anchor="middle" font-size="14" style="fill:var(--ink)">.text 代码段（存放指令）</text><rect x="310" y="300" width="338" height="26" rx="4" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.2"/><text x="479" y="318" text-anchor="middle" font-size="14" style="fill:var(--ink)">.data / Heap / Stack（存放各类数据）</text></svg>
<!-- vl-svg-end -->
