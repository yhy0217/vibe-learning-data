---
id: nmx4hh6b93i22
title: 存储阵列寻址与 Column MUX 机制
summary: 解析地址经行列译码器与 Column MUX 寻址的硬件路径，厘清物理行宽与字/字节读出的工程权衡。
tags: [Memory Array, Decoder vs MUX, Cache, DRAM]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx4gxgjfo3xt
sourceThread: mx3xo80exa51
createdAt: "2026-12-01T09:17:26.709Z"
updatedAt: "2026-12-01T09:17:26.709Z"
---

## 核心定位

解决大容量存储阵列（SRAM Cache / DRAM）在**容量扩张与物理纵横比、感测放大器复用、访存局部性**之间的矛盾。本质是通过 **Row / Column / Byte Offset** 三级寻址，用「宽物理行 + Column MUX（列多路复用器）」把**物理行宽**与**逻辑读出粒度**解耦。

## 结构骨架

- **地址切分（Address Partitioning）**：以 32-bit 字节地址为例，拆为 `Row Addr`（选物理行）+ `Col Addr`（选行内列/字）+ `Byte Offset`（末端切单字节）。
- **Stage 1 · 行选通（Row Access）**：
  `Row Addr` → **Row Decoder（行译码器）**输出 **One-Hot（独热码）** → 仅拉高一根 **Wordline（WL，字线）** → 整行所有存储单元同时接通位线。
- **Stage 2 · 列选通与放大（Column Access）**：
  `Col Addr` → **Column Decoder（列译码器）**输出独热控制信号 → 控制底部的 **Column MUX（模拟传输管开关阵）**选通目标列 → 送入共享的 **Sense Amp（感测放大器）**放大微弱模拟压差。
- **Stage 3 · 粒度裁剪（Block/Word → Byte）**：
  - **SRAM Cache**：Column MUX 从物理行中挑出目标 Word（如 64-bit）或目标 Cache Line（512-bit），末端再由 **Byte MUX** 按 `Byte Offset` 切出 1 Byte。
  - **DRAM 主存**：`ACTIVATE` 将整行（1~8 KB）锁入 **Row Buffer（行缓冲）** → Column MUX 配合 **Burst Mode（突发传输，如 BL8）**连续 8 拍 × 64-bit 搬运整条 64-Byte Cache Line 进 CPU → 最后按 `Byte Offset` 切出目标字节。

## 关键权衡（Tradeoffs）

### 1. Decoder vs Column MUX 电路本质

| 部件 | 映射关系 | 电路实现 | 承载信号 |
| :--- | :--- | :--- | :--- |
| **Decoder（译码器）** | $k \to 2^k$ | AND / NAND 逻辑门 | 仅产生 **One-Hot 数字控制信号**，不传数据 |
| **Column MUX（列多路复用器）** | $M \to 1$ | 模拟传输管开关阵 | 直接承载**位线微弱模拟压差**，由 Col Decoder 控制通断 |

### 2. 为什么不能都做成 Register File（去掉 Column MUX）？

| 结构 | 物理行宽 vs 读出粒度 | 是否用 Column MUX | 核心工程权衡 |
| :--- | :--- | :--- | :--- |
| **Register File** | 一行 = 1 个寄存器（32/64-bit） | 否 | 容量极小，优先极致低延迟，无需折中阵列形状 |
| **SRAM Cache** | 1 行 = 1 条或 4~8 条 Cache Line | 是（如 4:1 / 8:1） | 避免阵列变成极细长「面条」；支持单字读出与 **Bit Interleaving** 抗错 |
| **DRAM 主存** | 1 行 = 1~8 KB（数千 bits） | 是 + BL8 突发传输 | 摊销耗时的 `ACTIVATE`，借 **Row Buffer Hit** 换取顺序访存低延迟 |

## 避坑与边界

1. **把 Row / Column Decoder 当成 MUX**：Decoder 只发独热控制信号；行方向只需 Row Decoder 拉高 WL，列方向是 **Column Decoder（控制）+ Column MUX（开关）**两兄弟配合。
2. **以为 Cache 按 Cache Line 读出就不需要 Column MUX**：物理行宽 ≠ 逻辑 Cache Line 宽。L1D 执行 `ld` 常只要 64-bit Word（需从 512-bit 行里 8 选 1）；大容量 L2/L3 为维持合理阵列纵横比，会把 4~8 条 Cache Line 横排在同一物理行，仍需 4:1 / 8:1 Column MUX。
3. **以为 Byte-addressable = 阵列一次只读 1 Byte**：主存与 Cache 底层都按 Word 或 64-Byte Cache Line 整块读出，直到数据路径末端才由 `Byte Offset` 切出目标字节。
4. **Column MUX 的隐藏红利——Bit Interleaving（位交错）**：SRAM 同行多字按位交错排布（`W0[0], W1[0], W2[0], W3[0]...`）接 4:1 Column MUX，高能粒子引发相邻双位翻转（**MBU**）时会分散到不同字上各错 1 bit，让 **SEC-DED ECC** 能够纠错。

## 10 秒自测

1. **Row Decoder 和 Column MUX 在电路功能与处理信号上有什么本质区别？**
<details><summary>点击核对要点</summary>Row Decoder 是逻辑门构成的 $k \to 2^k$ 信号发生器，只输出 One-Hot 数字控制信号去拉高字线；Column MUX 是 $M \to 1$ 模拟传输管开关阵，由 Column Decoder 控制，直接切通并传递位线上的微弱模拟压差给 Sense Amp。</details>

2. **大容量 L2/L3 Cache 即使每次整条读出 64-Byte Cache Line，为什么仍保留 Column MUX？**
<details><summary>点击核对要点</summary>一是为了防止阵列变成极细长的「面条」，会把 4~8 条 Cache Line 横排在同一物理行，再用 4:1 / 8:1 Column MUX 选出目标行；二是配合 Bit Interleaving（位交错）把物理相邻的多位翻转（MBU）拆散成各字 1-bit 错误，供 SEC-DED ECC 纠错。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 600 450" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--ink-2)"/></marker><marker id="arr-a" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--accent)"/></marker></defs><g><rect x="18" y="18" width="108" height="38" rx="4" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="72" y="35" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Row Addr</text><text x="72" y="50" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">行地址（高位）</text><rect x="126" y="18" width="116" height="38" rx="4" style="fill:var(--paper);stroke:var(--ink-2);stroke-width:1.5"/><text x="184" y="35" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Col Addr</text><text x="184" y="50" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">列地址（中位）</text><rect x="242" y="18" width="112" height="38" rx="4" style="fill:var(--code-bg);stroke:var(--ink-2);stroke-width:1.5"/><text x="298" y="35" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Byte Offset</text><text x="298" y="50" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">字节偏移（低位）</text><rect data-step="1-1" x="14" y="14" width="344" height="46" rx="6" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-step="2"><path d="M56,56 L56,110" style="fill:none;stroke:var(--accent);stroke-width:2" marker-end="url(#arr-a)"/><rect x="18" y="114" width="76" height="90" rx="6" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="56" y="146" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Row</text><text x="56" y="163" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Decoder</text><text x="56" y="182" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">译码器</text><text x="190" y="101" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">物理阵列（整行激活）</text><rect x="114" y="108" width="152" height="100" rx="4" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.5"/><line x1="94" y1="124" x2="114" y2="124" style="stroke:var(--ink-3);stroke-width:1.5"/><line x1="94" y1="147" x2="114" y2="147" style="stroke:var(--r-causes);stroke-width:2.5"/><text x="104" y="142" text-anchor="middle" font-size="11" font-weight="bold" style="fill:var(--r-causes)">WL</text><line x1="94" y1="170" x2="114" y2="170" style="stroke:var(--ink-3);stroke-width:1.5"/><line x1="94" y1="193" x2="114" y2="193" style="stroke:var(--ink-3);stroke-width:1.5"/><rect x="117" y="114" width="146" height="20" style="fill:var(--paper);stroke:var(--rule)"/><rect x="117" y="137" width="146" height="22" style="fill:var(--accent-soft);stroke:var(--r-causes);stroke-width:1.8"/><line x1="154" y1="137" x2="154" y2="159" style="stroke:var(--r-causes);stroke-width:1"/><line x1="190" y1="137" x2="190" y2="159" style="stroke:var(--r-causes);stroke-width:1"/><line x1="227" y1="137" x2="227" y2="159" style="stroke:var(--r-causes);stroke-width:1"/><text x="135" y="152" text-anchor="middle" font-size="12" style="fill:var(--ink)">W0</text><text x="172" y="152" text-anchor="middle" font-size="12" style="fill:var(--ink)">W1</text><text x="208" y="152" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-causes)">W2</text><text x="245" y="152" text-anchor="middle" font-size="12" style="fill:var(--ink)">W3</text><rect x="117" y="161" width="146" height="20" style="fill:var(--paper);stroke:var(--rule)"/><rect x="117" y="184" width="146" height="20" style="fill:var(--paper);stroke:var(--rule)"/><rect data-step="2-2" x="14" y="104" width="256" height="108" rx="6" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-step="3"><path d="M184,56 L184,74 L318,74 L318,248" style="fill:none;stroke:var(--accent);stroke-width:2" marker-end="url(#arr-a)"/><rect x="280" y="252" width="76" height="52" rx="6" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="318" y="271" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Col</text><text x="318" y="287" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Decoder</text><text x="318" y="300" text-anchor="middle" font-size="11" style="fill:var(--ink-2)">独热选通</text><line x1="135" y1="208" x2="135" y2="252" style="stroke:var(--ink-3);stroke-width:1.5"/><line x1="172" y1="208" x2="172" y2="252" style="stroke:var(--ink-3);stroke-width:1.5"/><line x1="208" y1="208" x2="208" y2="252" style="stroke:var(--r-causes);stroke-width:2.5"/><line x1="245" y1="208" x2="245" y2="252" style="stroke:var(--ink-3);stroke-width:1.5"/><rect x="114" y="252" width="152" height="46" rx="6" style="fill:var(--paper);stroke:var(--ink-2);stroke-width:1.5"/><text x="190" y="271" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Column MUX</text><text x="190" y="289" text-anchor="middle" font-size="12" style="fill:var(--r-causes)">只闭合 W2 开关</text><path d="M280,276 L268,276" style="fill:none;stroke:var(--r-causes);stroke-width:2" marker-end="url(#arr-a)"/><text x="273" y="246" text-anchor="middle" font-size="11" font-weight="bold" style="fill:var(--r-causes)">Y2</text><path d="M208,298 L208,308 L190,308 L190,316" style="fill:none;stroke:var(--r-causes);stroke-width:2" marker-end="url(#arr-a)"/><rect x="132" y="318" width="116" height="28" rx="5" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="190" y="337" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Sense Amp 放大</text><rect data-step="3-3" x="110" y="248" width="250" height="102" rx="6" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-step="4"><path d="M342,56 L342,66 L364,66 L364,395 L264,395" style="fill:none;stroke:var(--ink-2);stroke-width:1.8" marker-end="url(#arr)"/><path d="M190,346 L190,370" style="fill:none;stroke:var(--ok);stroke-width:2.2" marker-end="url(#arr)"/><text x="182" y="363" text-anchor="end" font-size="12" style="fill:var(--ink-2)">64-bit 字</text><rect x="118" y="372" width="144" height="46" rx="6" style="fill:var(--sheet);stroke:var(--ok);stroke-width:2"/><text x="190" y="392" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">Byte MUX（字节切片）</text><text x="190" y="410" text-anchor="middle" font-size="12" style="fill:var(--ok)">输出目标 1 Byte 给 CPU</text><rect data-step="4-4" x="114" y="368" width="152" height="54" rx="6" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="1" font-size="14.5" style="fill:var(--ink)"><text x="380" y="30">字节地址先被切成三段：</text><text x="380" y="51"><tspan font-weight="bold">Row Addr</tspan> 找物理行，</text><text x="380" y="72"><tspan font-weight="bold">Col Addr</tspan> 选行内哪一列，</text><text x="380" y="93"><tspan font-weight="bold">Byte Offset</tspan> 留到最后切字节。</text></g><g data-say="2" font-size="14.5" style="fill:var(--ink)"><text x="380" y="128"><tspan font-weight="bold">Row Decoder</tspan> 不是 MUX，</text><text x="380" y="149">它是译码器：把二进制行号</text><text x="380" y="170">转成独热码（仅拉高一根 WL），</text><text x="380" y="191">一口气打开整行所有字。</text></g><g data-say="3" font-size="14.5" style="fill:var(--ink)"><text x="380" y="228"><tspan font-weight="bold">Col Decoder</tspan> 也是译码器，</text><text x="380" y="249">只拉高 Y2 控制底下的</text><text x="380" y="270"><tspan font-weight="bold">Column MUX</tspan>（开关阵），</text><text x="380" y="291">把目标字 W2 送进</text><text x="380" y="312">Sense Amp 放大读出。</text></g><g data-say="4" font-size="14.5" style="fill:var(--ink)"><text x="380" y="350">阵列不按单字节读，而是</text><text x="380" y="371">先读出一整个 64-bit 字；</text><text x="380" y="392">最后由 <tspan font-weight="bold">Byte MUX</tspan> 按低位</text><text x="380" y="413">偏移切出 CPU 要的 1 Byte。</text></g></svg>
<!-- vl-svg-end -->
