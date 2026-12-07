---
id: nmx4grczm34zj
title: DRAM 破坏性读取与 Row Buffer
summary: 解析 DRAM 破坏性读取的电荷共享、Sense Amp 自动回写与覆写机制，及与 SRAM 结构的差异。
tags: [DRAM, Row Buffer, Sense Amp, SRAM]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mx4gp7u3vfcy
sourceThread: mx3xo80exa51
createdAt: "2026-12-01T08:57:22.306Z"
updatedAt: "2026-12-01T08:57:22.306Z"
---

## 核心定位
DRAM 用极小的 **1T1C（单晶体管单电容）** 换取超高存储密度，代价是**破坏性读取（Destructive Read）**。整个读写机制的核心抓手：**趁着字线 Wordline (WL) 没关，由底部的 Sense Amp（灵敏放大器）把读毁的数据放大锁存并自动回写；写操作则是强行顶翻它，顺位线把新值硬灌回电容。**

## 结构骨架
- **Stage 1 · 激活与破坏性读取（Row Activation & Destructive Read）**
  - 拉高 `WL` 打开整行访问晶体管 -> 小电容与寄生电容巨大的 `Bitline (BL，位线)` 发生**电荷共享（Charge Sharing）**。
  - 电容电量瞬间被摊薄放空，原数据在读取瞬间已被破坏，仅在 `BL` 上留下微弱电压偏移（$\Delta V$）。
- **Stage 2 · 放大锁存与自动回写（Sensing & Auto-Restore）**
  - `Sense Amp` 检测到微弱 $\Delta V$，将其拉满至完整 $V_{dd}$ 或 $0V$ 并锁存，整行锁存器构成 **Row Buffer（行缓冲）**。
  - 因为 `WL` 仍处于开启状态，满幅电压顺着 `BL` 自动给原电容重新充满电（Restore），完成数据抢救。
- **Stage 3 · 列选读取（Column Read）**
  - 拉高 `CSL (Column Select Line，列选线)`，直接从已锁存的 `Row Buffer` 中挑出目标列输出，无需再动电容。
- **Stage 4 · 强行覆写（Write / Overwrite）**
  - 复用已打开的行，拉高 `CSL` 选中目标列。
  - 驱动力更强的 `Write Driver（写驱动器）` 灌入新电压（如 $0V$），靠大电流硬生生**顶翻 `Sense Amp` 锁存态**。
  - 因 `WL` 一直开着，新电压顺 `BL` 反向给目标电容强行充/放电，使 `Row Buffer` 与电容同步更新。

## 关键权衡（Tradeoffs）
| 维度 | DRAM 阵列 | 大容量 SRAM Cache | SRAM 寄存器堆（Register File） |
| :--- | :--- | :--- | :--- |
| **读取特性** | **破坏性**，必须靠 Sense Amp 自动回写 | 非破坏性（6T 交叉反相器锁存） | 非破坏性，直读直写 |
| **Row Buffer + 列选** | **有**（整行激活入 Row Buffer + CSL 选列） | **有列选（Column Mux）**（优化阵列纵横比），无回写型 Row Buffer | **无**（按字宽直接组织，多端口并行） |
| **核心权衡** | 极高密度 / 低成本，换取高延迟与复杂时序 | 兼顾容量与速度 | 极低延迟与多端口并发，面积开销最大 |

## 避坑与边界
- **误区 1：把「破坏性读取」理解成「读完要额外发一次写指令救数据」** -> 错。Restore 是 `Sense Amp` 拉满电压后，趁 `WL` 未关时在读取过程内**顺着位线自动完成**的物理回充。
- **误区 2：以为所有 SRAM 都像 DRAM 一样用「Row Buffer + 列选择器」** -> 错。SRAM 寄存器堆追求极低延迟与多端口直出，不搞整行缓存再选列；大容量 SRAM Cache 虽会用「整行激活 + 列选择器」，但属于非破坏性读取，不需要靠 `Sense Amp` 救回电荷。
- **误区 3：以为写操作是绕过 Sense Amp 直接给电容充电** -> 错。写操作复用已打开的 `WL` 和 `CSL`，靠强 `Write Driver` 反向顶翻 `Sense Amp`，同步改写 `Row Buffer` 与目标电容。

## 10 秒自测
1. 为什么 DRAM 读操作能顺便完成 Restore（回写），写操作能同步改写目标电容？共同的物理前提是什么？
2. SRAM 寄存器堆与大容量 SRAM Cache 在「整行激活 + 列选择器」设计上有什么区别？

<details><summary>点击核对要点</summary>

1. **共同前提是 `WL` 保持开启**：读时 `Sense Amp` 拉满 $V_{dd}/0V$ 后，电压顺着未关的 `BL` 和 `WL` 自动回充原电容；写时强 `Write Driver` 顶翻 `Sense Amp` 后，同样顺着未关的通路强行给目标电容充/放电。
2. **SRAM 寄存器堆不用**「Row Buffer + 列选择器」，按字宽直接多端口读写；**大容量 SRAM Cache 会用**「整行激活 + 列选择器」优化阵列布局，但因非破坏性读取，无需像 DRAM 那样靠 `Sense Amp` 充当回写型 Row Buffer。

</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 600 364" xmlns="http://www.w3.org/2000/svg"><defs><marker id="a" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--ink-2)"/></marker><marker id="ar" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--r-contrast)"/></marker><marker id="ag" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--ok)"/></marker><marker id="ao" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--r-causes)"/></marker></defs><rect x="24" y="20" width="250" height="88" rx="8" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.5"/><line x1="36" y1="44" x2="262" y2="44" style="stroke:var(--accent);stroke-width:2"/><text x="149" y="38" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--accent)">字线 WL（全程保持开启）</text><rect x="36" y="52" width="62" height="46" rx="5" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="67" y="72" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">小电容</text><text x="67" y="90" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">存电荷</text><rect x="112" y="58" width="74" height="34" rx="5" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.5"/><text x="149" y="79" text-anchor="middle" font-size="13" style="fill:var(--ink)">NMOS 开关</text><line x1="98" y1="75" x2="112" y2="75" style="stroke:var(--ink-2);stroke-width:1.5"/><line x1="149" y1="108" x2="149" y2="186" style="stroke:var(--ink-2);stroke-width:2.5"/><text x="139" y="152" text-anchor="end" font-size="13" font-weight="bold" style="fill:var(--ink-2)">长位线 BL</text><rect x="24" y="186" width="250" height="64" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="149" y="208" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Sense Amp（Row Buffer 1 位）</text><line x1="149" y1="250" x2="149" y2="282" style="stroke:var(--ink-2);stroke-width:2"/><rect x="94" y="256" width="110" height="20" rx="4" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.2"/><text x="149" y="270" text-anchor="middle" font-size="12" style="fill:var(--ink)">CSL 列选开关</text><rect x="24" y="284" width="250" height="60" rx="8" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.5"/><text x="149" y="308" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">Write Driver（强写驱动器）</text><g data-step="1-1"><rect x="20" y="16" width="258" height="96" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/><rect x="196" y="52" width="68" height="46" rx="5" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.5"/><text x="230" y="72" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-contrast)">电量放空</text><text x="230" y="89" text-anchor="middle" font-size="12" style="fill:var(--r-contrast)">≈0.52Vdd</text><line x1="166" y1="116" x2="166" y2="176" marker-end="url(#ar)" style="stroke:var(--r-contrast);stroke-width:2.2"/><text x="176" y="152" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">电荷漏出</text><text x="149" y="234" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">感应到微弱电压 +ΔV</text><text x="149" y="330" text-anchor="middle" font-size="13" style="fill:var(--ink-3)">读操作时关闭，不干扰</text></g><g data-step="2-2"><rect x="20" y="182" width="258" height="72" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/><rect x="196" y="52" width="68" height="46" rx="5" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.5"/><text x="230" y="72" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">自动补满</text><text x="230" y="89" text-anchor="middle" font-size="12" style="fill:var(--ok)">恢复 Vdd</text><line x1="166" y1="176" x2="166" y2="116" marker-end="url(#ag)" style="stroke:var(--ok);stroke-width:2.2"/><text x="176" y="152" font-size="13" font-weight="bold" style="fill:var(--ok)">Vdd 回充</text><text x="149" y="234" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ok)">正反馈拉满 Vdd，锁存 1</text><text x="149" y="330" text-anchor="middle" font-size="13" style="fill:var(--ink-3)">读操作时关闭，不干扰</text></g><g data-step="3-3"><rect x="20" y="280" width="258" height="68" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/><rect x="196" y="52" width="68" height="46" rx="5" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.2"/><text x="230" y="72" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">仍是旧值 1</text><text x="230" y="89" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">等待改写</text><line x1="166" y1="282" x2="166" y2="254" marker-end="url(#ao)" style="stroke:var(--r-causes);stroke-width:2.5"/><text x="149" y="234" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-causes)">被强电流硬生生顶翻成 0V</text><text x="149" y="330" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-causes)">开启！强灌 0V 冲进本列</text></g><g data-step="4-4"><rect x="20" y="16" width="258" height="96" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/><rect x="196" y="52" width="68" height="46" rx="5" style="fill:var(--sheet);stroke:var(--r-causes);stroke-width:1.5"/><text x="230" y="72" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-causes)">电荷抽干</text><text x="230" y="89" text-anchor="middle" font-size="12" style="fill:var(--r-causes)">新值 0V</text><line x1="166" y1="176" x2="166" y2="116" marker-end="url(#ao)" style="stroke:var(--r-causes);stroke-width:2.2"/><text x="176" y="152" font-size="13" font-weight="bold" style="fill:var(--r-causes)">0V 抽干</text><text x="149" y="234" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-causes)">稳定锁存新值 0（0V）</text><text x="149" y="330" text-anchor="middle" font-size="13" style="fill:var(--r-causes)">写入完成，其他列不受影响</text></g><g data-say="1"><text x="300" y="36" font-size="14.5" style="fill:var(--ink)"><tspan font-weight="bold">破坏性读取（Destructive Read）</tspan></text><text x="300" y="56" font-size="14.5" style="fill:var(--ink)">打开 WL 后，小电容电荷漏进大位线</text><text x="300" y="76" font-size="14.5" style="fill:var(--ink)">里，就像小杯热水倒进大盆温水，电容</text><text x="300" y="96" font-size="14.5" style="fill:var(--ink)">自身电量被摊薄放空，原数据被毁了。</text></g><g data-say="2"><text x="300" y="124" font-size="14.5" style="fill:var(--ink)"><tspan font-weight="bold">放大锁存与自动回写（Restore）</tspan></text><text x="300" y="144" font-size="14.5" style="fill:var(--ink)">Sense Amp 瞬间把微弱电压拉满 Vdd</text><text x="300" y="164" font-size="14.5" style="fill:var(--ink)">并锁成 Row Buffer；因为 WL 还开着，</text><text x="300" y="184" font-size="14.5" style="fill:var(--ink)">满电电压顺位线自动把电容重新充满。</text></g><g data-say="3"><text x="300" y="212" font-size="14.5" style="fill:var(--ink)"><tspan font-weight="bold">写操作：强行顶翻 Row Buffer</tspan></text><text x="300" y="232" font-size="14.5" style="fill:var(--ink)">复用已打开的行，拉高 CSL 选中目标</text><text x="300" y="252" font-size="14.5" style="fill:var(--ink)">列；强力 Write Driver 灌入 0V，靠</text><text x="300" y="272" font-size="14.5" style="fill:var(--ink)">大电流硬生生把 Sense Amp 顶翻成 0。</text></g><g data-say="4"><text x="300" y="300" font-size="14.5" style="fill:var(--ink)"><tspan font-weight="bold">顺位线强行改写目标电容</tspan></text><text x="300" y="320" font-size="14.5" style="fill:var(--ink)">因为 WL 一直开着，被压到 0V 的位线</text><text x="300" y="340" font-size="14.5" style="fill:var(--ink)">顺着开关把电容抽干，两者同步变 0。</text></g></svg>
<!-- vl-svg-end -->
