---
id: nmxgwpcm0feyu
title: PLA（可编程逻辑阵列）与全译码压缩
summary: "用可编程 AND/OR 阵列实现 SOP 控制逻辑，借助 Don't Care 不接线消除 ROM 的 2^N 全译码膨胀。"
tags: [PLA, Control Logic, SOP, ECE 320]
sourceTopic: mxbjd0hcwtp
sourceTitle: "Unit 4: datapath"
sourceQa: mxgwhbktruwl
sourceThread: mxgvaoc87jtm
createdAt: "2026-12-10T01:56:56.472Z"
updatedAt: "2026-12-10T01:56:56.472Z"
---

## 核心定位

**PLA（Programmable Logic Array，可编程逻辑阵列）** 解决的是 **ROM（Read-Only Memory）** 做控制逻辑时的全译码规模爆炸问题：ROM 的固定行译码器会强行枚举 $N$ 位输入的全部 $2^N$ 种组合，而 PLA 用可编程的 **AND Plane（与阵列）** 替换固定译码器，按 **SOP（Sum of Products，积之和）** 形式只为有效规则布线，把成千上万行压缩为几十个 **Product Term（乘积项）**。

## 结构骨架

数字电路中的任意组合控制逻辑均可表示为 SOP 形式，PLA 按数据流分为三层：

1. **输入缓冲与反相层（Input & Inverter）**
   - 每个输入位同时提供「原信号」和「反相信号」两条竖线（例如 `BrEq` 与 `~BrEq`）。
2. **AND Plane（与阵列）-> 生成 Product Term（乘积项）**
   - 每条横线代表一条指令/条件匹配规则（如 `P1`, `P2`）：
     - 该位必须为 `1` -> 连接原信号线；
     - 该位必须为 `0` -> 连接反相信号线；
     - 该位为 **Don't Care（`X`，无关项）** -> **两根线都不连**，单行直接覆盖多种输入组合，消除全译码。
3. **OR Plane（或阵列）-> 汇总控制输出**
   - 将所有能使某控制信号为 `1` 的乘积项接入对应的 OR 竖线（例如 `PCSel = P2 + P3`）。
   - 天然支持多条规则同时命中并合并输出，无需强制行间互斥。

## 关键权衡（Tradeoffs）

| 维度 | ROM（固定行译码 + 可编程存储） | PLA（可编程 AND + 可编程 OR） |
| :--- | :--- | :--- |
| **前端结构** | 固定 Row Decoder（全译码） | 可编程 AND Plane（按需匹配） |
| **阵列行数** | 固定 $2^N$ 行，随输入位数指数膨胀 | 仅取决于有效 Product Term 数量，高度压缩 |
| **Don't Care 处理** | 无法忽略，必须拆成多行（如 `sw` 不关心 `BrEq` 也得占两行） | 两根输入线都不连，单行天然合并 |
| **行间互斥要求** | 必须 One-hot（互斥），防 Bitline 驱动冲突 | 无需互斥，OR Plane 可直接合并多条命中项 |
| **典型适用场景** | 真值表稠密、通用查表存储 | CPU Control Unit 等规则稀疏、含大量 `X` 的控制逻辑 |

## 避坑与边界

- **Don't Care (`X`) 是「都不连」，不是接 `0` 或 `1`**：在 AND Plane 中，不关心的输入位必须断开原信号与反相信号两条线；误连会导致乘积项被锁死或漏匹配。
- **PLA 不需要像 ROM 那样硬逼行互斥**：ROM 靠全译码保证同一时刻只有一行激活；PLA 的 OR Plane 天生执行逻辑或，多条 Product Term 同时为 `1` 不会产生冲突。
- **压缩收益依赖逻辑可化简度**：若真值表几乎没有 Don't Care 可合并（例如多输入异或/奇偶校验），乘积项数量仍会逼近指数级，PLA 的面积优势会消失。

## 10 秒自测

1. 在 PLA 的 AND Plane 中，某条指令规则完全不关心输入 `BrEq`（即 `Don't Care`），硬件上怎么连线？
2. 为什么 PLA 可以让多条 Product Term 同时命中，而 ROM 的行译码必须保证每次只选中一行？

<details><summary>点击核对要点</summary>

1. `BrEq` 和 `~BrEq` **两根竖线都不连**，这样无论 `BrEq` 为 `0` 还是 `1` 都不影响该乘积项的与运算结果。
2. PLA 后级是 **OR Plane**，多行同时为 `1` 会被安全做逻辑或合并（如 `P2 + P3`）；而 ROM 需要避免多行同时驱动同一条 Bitline 引发冲突，因此前端 Row Decoder 必须做互斥的全译码。

</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 860 472" xmlns="http://www.w3.org/2000/svg"><text x="126" y="24" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Op1</text><text x="240" y="24" font-size="13.5" font-weight="bold" style="fill:var(--ink)">Op0</text><text x="350" y="24" font-size="13.5" font-weight="bold" style="fill:var(--ink)">BrEq</text><path d="M 138,30 V 312" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><path d="M 138,38 H 186 V 48" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><circle cx="138" cy="38" r="3.2" style="fill:var(--ink)"/><polygon points="178,48 194,48 186,62" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.6"/><circle cx="186" cy="65" r="3" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.6"/><path d="M 186,68 V 312" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><path d="M 252,30 V 312" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><path d="M 252,38 H 300 V 48" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><circle cx="252" cy="38" r="3.2" style="fill:var(--ink)"/><polygon points="292,48 308,48 300,62" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.6"/><circle cx="300" cy="65" r="3" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.6"/><path d="M 300,68 V 312" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><path d="M 366,30 V 312" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><path d="M 366,38 H 414 V 48" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><circle cx="366" cy="38" r="3.2" style="fill:var(--ink)"/><polygon points="406,48 422,48 414,62" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.6"/><circle cx="414" cy="65" r="3" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.6"/><path d="M 414,68 V 312" style="fill:none;stroke:var(--ink);stroke-width:1.8"/><text x="125" y="96" font-size="12" style="fill:var(--ink-2)">Op1</text><text x="170" y="96" font-size="12" style="fill:var(--ink-2)">~Op1</text><text x="239" y="96" font-size="12" style="fill:var(--ink-2)">Op0</text><text x="284" y="96" font-size="12" style="fill:var(--ink-2)">~Op0</text><text x="351" y="96" font-size="12" style="fill:var(--ink-2)">BrEq</text><text x="396" y="96" font-size="12" style="fill:var(--ink-2)">~BrEq</text><rect x="104" y="106" width="388" height="212" rx="8" style="fill:var(--paper);fill-opacity:0.55;stroke:var(--accent);stroke-width:1.6;stroke-dasharray:5,4"/><rect x="610" y="106" width="230" height="212" rx="8" style="fill:var(--paper);fill-opacity:0.55;stroke:var(--ok);stroke-width:1.6;stroke-dasharray:5,4"/><text x="186" y="338" font-size="13.5" font-weight="bold" style="fill:var(--accent)">AND Plane（可编程与阵列）</text><text x="622" y="96" font-size="13.5" font-weight="bold" style="fill:var(--ok)">OR Plane（可编程或阵列）</text><rect x="354" y="142" width="72" height="28" rx="5" style="fill:var(--marker);fill-opacity:0.4;stroke:var(--r-causes);stroke-width:1.4;stroke-dasharray:4,3"/><text x="340" y="132" font-size="12" font-weight="bold" style="fill:var(--r-causes)">两根都不连 = X</text><text x="18" y="160" font-size="13.5" font-weight="bold" style="fill:var(--ink)">P1 (sw)</text><path d="M 118,156 H 448" style="fill:none;stroke:var(--ink);stroke-width:2"/><path d="M 448,142 L 462,142 A 14,14 0 0,1 462,170 L 448,170 Z" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><path d="M 476,156 H 824" style="fill:none;stroke:var(--ink);stroke-width:2"/><circle cx="138" cy="156" r="4.5" style="fill:var(--accent)"/><circle cx="300" cy="156" r="4.5" style="fill:var(--accent)"/><text x="506" y="148" font-size="12.5" style="fill:var(--ink-2)">Op1 · ~Op0</text><text x="18" y="222" font-size="13.5" font-weight="bold" style="fill:var(--ink)">P2 (beq)</text><path d="M 118,218 H 448" style="fill:none;stroke:var(--ink);stroke-width:2"/><path d="M 448,204 L 462,204 A 14,14 0 0,1 462,232 L 448,232 Z" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><path d="M 476,218 H 824" style="fill:none;stroke:var(--ink);stroke-width:2"/><circle cx="138" cy="218" r="4.5" style="fill:var(--accent)"/><circle cx="252" cy="218" r="4.5" style="fill:var(--accent)"/><circle cx="366" cy="218" r="4.5" style="fill:var(--accent)"/><text x="492" y="210" font-size="12.5" style="fill:var(--ink-2)">Op1 · Op0 · BrEq</text><text x="18" y="284" font-size="13.5" font-weight="bold" style="fill:var(--ink)">P3 (jal)</text><path d="M 118,280 H 448" style="fill:none;stroke:var(--ink);stroke-width:2"/><path d="M 448,266 L 462,266 A 14,14 0 0,1 462,294 L 448,294 Z" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><path d="M 476,280 H 824" style="fill:none;stroke:var(--ink);stroke-width:2"/><circle cx="186" cy="280" r="4.5" style="fill:var(--accent)"/><circle cx="252" cy="280" r="4.5" style="fill:var(--accent)"/><text x="506" y="272" font-size="12.5" style="fill:var(--ink-2)">~Op1 · Op0</text><path d="M 668,120 V 328" style="fill:none;stroke:var(--ink);stroke-width:2"/><path d="M 778,120 V 328" style="fill:none;stroke:var(--ink);stroke-width:2"/><circle cx="668" cy="156" r="4.5" style="fill:var(--ok)"/><circle cx="778" cy="218" r="4.5" style="fill:var(--ok)"/><circle cx="778" cy="280" r="4.5" style="fill:var(--ok)"/><path d="M 652,324 Q 668,332 684,324 L 684,336 Q 684,350 668,358 Q 652,350 652,336 Z" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.8"/><path d="M 762,324 Q 778,332 794,324 L 794,336 Q 794,350 778,358 Q 762,350 762,336 Z" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.8"/><text x="638" y="378" font-size="14" font-weight="bold" style="fill:var(--ok)">MemRW</text><text x="756" y="378" font-size="14" font-weight="bold" style="fill:var(--ok)">PCSel</text><rect x="16" y="394" width="422" height="64" rx="8" style="fill:var(--sheet);stroke:var(--r-causes);stroke-width:1.4"/><text x="30" y="418" font-size="13" font-weight="bold" style="fill:var(--r-causes)">怎么干掉全译码？两根线都不连 = Don't Care (X)</text><text x="30" y="440" font-size="13" style="fill:var(--ink-2)">P1 不连 BrEq 和 ~BrEq，1 行顶 ROM 里 2 行；8 行压成 3 行！</text><rect x="452" y="394" width="392" height="64" rx="8" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.4"/><text x="466" y="418" font-size="13" font-weight="bold" style="fill:var(--ok)">为什么不用 One-Hot？OR 阵列天生允许合并</text><text x="466" y="440" font-size="13" style="fill:var(--ink-2)">PCSel = P2 + P3，任意相关行命中就出 1，不会信号打架。</text></svg>
<!-- vl-svg-end -->
