---
id: nmx4ho53e3tqf
title: 存储阵列布局、Word 与多级选路（MUX）
summary: 解析存储阵列为何追求方正，辨析 Word 与 Page 跨层概念，并拆解 Register File、Cache 与 DRAM 的选路机制。
tags: [Memory Hierarchy, Column MUX, "DRAM & Cache", ISA Word]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx4hm692la02
sourceThread: mx3xo80exa51
createdAt: "2026-12-01T09:22:51.722Z"
updatedAt: "2026-12-01T09:22:51.722Z"
---

## 核心定位

物理芯片的金属导线延迟（**RC Delay**）决定了存储阵列必须保持方正，而方正布局又直接催生了跨层级的 **Column MUX（列选择器）** 与 **Burst（突发传输）** 选路架构；同时厘清硬件物理行、ISA 字长与 OS 内存页的边界，避免跨层混淆。

## 结构骨架

### 1. 阵列方正的物理根因
- **RC Delay（电阻-电容延迟）**：导线长度翻倍时，电阻与电容同步翻倍，延迟按平方恶化（$t \propto L^2$）。
- **几何最优解**：在总容量（面积 $W \times H$）固定时，**正方形**能使最长的 Wordline（字线）或 Bitline（位线）尽可能短，压低访问延迟。

### 2. 三类存储器的选路与数据流
- **Register File（寄存器堆）**
  - 结构：容量极小（如 32 个），一行即一个完整寄存器。
  - 选路：**无 Column MUX**，仅由 Row Decoder 选行后整行读出。
- **Cache（高速缓存）**
  - **Column MUX（物理布局需要）**：为凑方正，同一物理行常塞入多条 Cache Line；电路将「行内选 Line」与「Line 内选 Word」合并进同一个 **Column Decoder + Column MUX**，一步切出。
  - **Way MUX（架构逻辑需要）**：在 **Set-Associative Cache（组相联缓存，如 8-way）** 中，硬件并行读出多路 Tag 与 Data；待比较器判定命中路后，由底部的 **Way MUX** 切出目标路并丢弃其余路。
- **Main Memory / DRAM（主存）**
  - 激活行：将一整行（如 8 KB）读出并锁存进 **Row Buffer（行缓冲）**。
  - 列选与突发：**Column Decoder + Column MUX（CSL 列选开关）** 定位目标起点，配合 **Burst（突发传输，如 BL = 8）** 内部列计数器连续递增，按总线宽度（64 bits = 8 Bytes）连吐 8 拍，凑满 **64-Byte Cache Line** 返回 CPU。

## 关键权衡（Tradeoffs）

| 层级 / 概念 | 物理 / 逻辑角色 | 典型宽度 / 选路机制 | 核心权衡 |
| :--- | :--- | :--- | :--- |
| **Register File** | CPU 内部操作数暂存 | 整行读出，无 Column MUX | 极致低延迟 vs 容量受限 |
| **Cache** | 片上局部性缓冲 | Column MUX（布局）+ Way MUX（相联度） | 延迟并行化（多路齐读）vs 动态功耗与面积 |
| **DRAM** | 主存大容量存储 | Row Buffer + 庞大 Column MUX + Burst | 高密度低成本 vs 行激活延迟（需靠 Burst 摊销） |
| **DRAM Row（DRAM Page）** | 硬件物理行（Row Buffer 粒度） | 几 KB（如 8 KB） | 物理阵列电气特性决定，与虚拟内存无关 |
| **OS Page（虚拟内存页）** | 操作系统虚拟地址映射与 **Page Fault** 粒度 | 通常 4 KB（或大页 2 MB） | 页表开销 vs 内部碎片 |

## 避坑与边界

1. **Word 不是 ALU 的「最小」处理单元**：教科书中的 **Machine Word（机器字）** 指的是 **Natural Width（原生字长）**——即通用寄存器、默认指针与 ALU 最顺手的宽度。硬件仍可处理 1B（`char`）/ 2B（`short`）（进寄存器后补位），也能借 **SIMD** 一次算 128–512 bits。
2. **ISA 历史命名坑**：具体指令集中的 `Word` 常因向后兼容而固化，不随 64 位寄存器变宽——**RISC-V** 中 `Word` 恒为 32 bits（`lw`），64 位叫 `Doubleword`（`ld`）；**x86-64** 沿袭 16 位时代，`Word` 恒为 16 bits，64 位叫 `Quadword`。
3. **DRAM Page $\neq$ Page Fault 里的 OS Page**：两者仅英文撞名。DRAM Row 是物理行，OS Page 是虚拟内存管理单元，属于不同抽象层，大小也常不相等。
4. **DRAM 同样有庞大的 Column MUX**：误以为「主存按 Word 访问所以无 Column MUX」是常见错觉；实际上 DRAM 一行宽达数 KB，必须依靠 CSL 列选开关 + Burst 才能按 64-bit 总线吐出数据。

## 10 秒自测

1. **在 8-way 组相联 Cache 中，Column MUX 和 Way MUX 分别解决什么问题？为什么不是先查 Tag 再读 Data？**
<details><summary>点击核对要点</summary>Column MUX 解决物理阵列方正布局带来的「一行多 Line / 位宽裁切」问题（合并选 Line 与选 Word）；Way MUX 解决组相联架构下的「多路命中选择」问题。并行读出 8 路 Tag 和 Data 再用 Way MUX 挑选，是为了把 Tag 比对和 Data 读取重叠，以功耗换取更低的访问延迟。</details>

2. **当 64-bit 总线的 DDR 内存收到一个 64-Byte Cache Line 的读取请求时，数据是如何从 8 KB 的 DRAM 行里交出来的？**
<details><summary>点击核对要点</summary>先激活整行（8 KB）锁进 Row Buffer -> 通过 Column Decoder + Column MUX（CSL）定位 64B 起点 -> 触发 Burst（BL = 8），列计数器连续递增 8 次，每次输出 8 Bytes（64 bits），凑齐 64 Bytes 送回 CPU。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 300" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr-m" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--accent)"/></marker></defs><text x="16" y="30" font-size="18" font-weight="bold" style="fill:var(--ink)">同样容量下，为什么存储阵列要尽量折成正方形？</text><rect x="16" y="48" width="318" height="236" rx="10" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.5"/><text x="30" y="74" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">不折行：细长面条阵列（慢且耗电）</text><rect x="54" y="90" width="44" height="176" rx="3" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:2"/><line x1="42" y1="118" x2="106" y2="118" style="stroke:var(--accent);stroke-width:2"/><line x1="76" y1="90" x2="76" y2="266" style="stroke:var(--r-contrast);stroke-width:2.5"/><text x="118" y="114" font-size="14" font-weight="bold" style="fill:var(--ink)">字线很短，但位线极长</text><text x="118" y="140" font-size="14" style="fill:var(--ink-2)">导线电阻与电容同时暴涨</text><text x="118" y="164" font-size="14" font-weight="bold" style="fill:var(--r-contrast)">RC 延迟随长度平方恶化</text><text x="118" y="192" font-size="14" style="fill:var(--ink-2)">微小存储单元很难推动</text><text x="118" y="214" font-size="14" style="fill:var(--ink-2)">整根超长位线的充放电</text><text x="118" y="248" font-size="14" style="fill:var(--ink-3)">例如 4096 行配 64 列</text><line x1="338" y1="166" x2="356" y2="166" style="stroke:var(--accent);stroke-width:2.5" marker-end="url(#arr-m)"/><rect x="362" y="48" width="342" height="236" rx="10" style="fill:var(--paper);stroke:var(--ok);stroke-width:1.5"/><text x="376" y="74" font-size="15" font-weight="bold" style="fill:var(--ok)">加 Column MUX 折行：正方形阵列（最优）</text><rect x="378" y="92" width="110" height="110" rx="3" style="fill:var(--sheet);stroke:var(--ok);stroke-width:2"/><line x1="378" y1="132" x2="488" y2="132" style="stroke:var(--accent);stroke-width:2"/><line x1="433" y1="92" x2="433" y2="202" style="stroke:var(--ok);stroke-width:2.5"/><rect x="378" y="212" width="110" height="32" rx="4" style="fill:var(--marker);stroke:var(--r-causes);stroke-width:1.5"/><text x="433" y="233" font-size="14" font-weight="bold" text-anchor="middle" style="fill:var(--ink)">Column MUX</text><text x="433" y="266" font-size="14" text-anchor="middle" style="fill:var(--ink-2)">底部选出目标列</text><text x="502" y="114" font-size="14" font-weight="bold" style="fill:var(--ink)">字线与位线长度均衡</text><text x="502" y="140" font-size="14" style="fill:var(--ink-2)">面积固定时，正方形的</text><text x="502" y="164" font-size="14" font-weight="bold" style="fill:var(--ok)">最长那条导线最短</text><text x="502" y="192" font-size="14" style="fill:var(--ink-2)">RC 延迟与充放电功耗</text><text x="502" y="214" font-size="14" style="fill:var(--ink-2)">同时压到最低点</text><text x="502" y="248" font-size="14" style="fill:var(--ink-3)">例如折成 512 行配 512 列</text></svg>
<!-- vl-svg-end -->
