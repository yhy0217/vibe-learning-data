---
id: nmxe42xmxb4i2
title: Cache 缺失优化：CWF 与早重启
summary: 通过优先返回缺失字并在到达时立即旁路转发，消除等待整条 Cache Line 传完的额外延迟，降低 Miss Penalty。
tags: [Cache, Miss Penalty, LFB, ECE 320]
sourceTopic: mx0yus8ao10
sourceTitle: "Unit 0-3: Course Overview & RISC-V Overview"
sourceQa: mxe40r3p2zwf
sourceThread: mxb82y1qqczf
createdAt: "2026-12-08T03:00:09.033Z"
updatedAt: "2026-12-08T03:00:09.033Z"
---

## 核心定位

解决 **Cache Miss Penalty（缺失惩罚）** 中「总线位宽小于 Cache Line，CPU 被迫干等整行传完」的阻塞瓶颈。本质是将 **Critical Word（急需字）的优先返回与旁路唤醒** 和 **整行后台填充** 解耦，让 CPU 拿到目标数据就立刻恢复执行。

## 结构骨架

以 **64B Cache Line** + **128-bit（16B/拍）总线**（整行需 4 拍）执行 `load x5, [0x1034]` 为例：

- **Stage 1：请求重排 -> Critical Word First（关键字优先，CWF）**
  - Miss 请求下发 L2/内存时携带目标字偏移（`+0x34`）。
  - 下级存储**第 1 拍先发回包含 `0x1034` 的 16B**，随后再绕回补发其余 48B，而非从 `0x1000` 顺序传输。
- **Stage 2：边到边转发 -> Early Restart（早重启）**
  - 第 1 拍数据落入 **Line Fill Buffer (LFB，行填充缓冲)**。
  - LFB 不等后面 48B 到齐，当拍直接 **Bypass（旁路转发）** `0x1034` 给流水线唤醒 `x5`，CPU 立即继续执行。
- **Stage 3：后台收尾 -> 整行写入 L1 SRAM**
  - LFB 在后台继续接收剩余 3 拍数据；凑齐完整 64B 后，再一次性写入 L1 Cache SRAM。

## 关键权衡（Tradeoffs）

| 方案 | CPU 恢复时机 | 硬件开销 | 收益与局限 |
| --- | --- | --- | --- |
| 传统整行填充 | 第 4 拍整行写完后 | 最低 | 实现简单，但 Miss Penalty 最大 |
| 仅 Early Restart | 顺序传到目标字所在拍 | 中（需 LFB Bypass） | 无需下级存储改序；目标字在行尾时几乎无收益 |
| **CWF + Early Restart** | **第 1 拍到达即唤醒** | 较高（需下级/总线支持关键字优先绕回） | 延迟降幅最大；若紧接着读同行未到达字仍会 Stall |

## 避坑与边界

- **「边到边转发」走的是 LFB Bypass，不是提前写 L1**：首拍只进 LFB 并旁路给流水线，绝不把残缺的 16B 写入 L1 SRAM；必须等 64B 全部齐备才整行写入，防止半成品行破坏 Cache 一致性与有效位语义。
- **CWF 必须配合 Early Restart 才有意义**：只改传输顺序却不在首拍到达时提前唤醒 CPU，总等待拍数不会减少。
- **受限于后续访存模式**：若紧随其后的指令马上访问同一 Cache Line 内尚未到达的其他偏移，CPU 仍需等待对应拍落入 LFB。

## 10 秒自测

1. 在 64B Cache Line、128-bit 总线（4 拍/行）下，`load x5, [0x1034]` 触发 Miss，**CWF** 和 **Early Restart** 各自省掉了哪一段等待？

<details><summary>点击核对要点</summary>

- **CWF** 省掉了「等前面 `0x1000~0x102F` 顺序传完」的等待，把目标 16B 提前到第 1 拍到达。
- **Early Restart** 省掉了「第 1 拍到达后等剩余 48B 凑齐并写入 L1」的等待，由 LFB 当拍直接 Bypass 给流水线唤醒 `x5`。

</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 760 252" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr-ok" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ok)"/></marker></defs><g font-family="system-ui, -apple-system, sans-serif"><text x="20" y="24" font-size="13" font-weight="bold" style="fill:var(--ink)">场景：CPU 执行 Load x5, [0x1034]（64B 缓存行分 4 拍传回，每拍 16B）</text><text x="236" y="48" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">第 1 拍</text><text x="372" y="48" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">第 2 拍</text><text x="508" y="48" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">第 3 拍</text><text x="644" y="48" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">第 4 拍</text><text x="20" y="78" font-size="13.5" font-weight="bold" style="fill:var(--ink)">普通顺序回填</text><text x="20" y="96" font-size="12" style="fill:var(--ink-2)">等整行凑齐</text><rect x="176" y="58" width="120" height="40" rx="5" style="fill:var(--code-bg);stroke:var(--ink-3);stroke-width:1.4"/><text x="236" y="83" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">0x1000..0F</text><rect x="312" y="58" width="120" height="40" rx="5" style="fill:var(--code-bg);stroke:var(--ink-3);stroke-width:1.4"/><text x="372" y="83" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">0x1010..1F</text><rect x="448" y="58" width="120" height="40" rx="5" style="fill:var(--code-bg);stroke:var(--ink-3);stroke-width:1.4"/><text x="508" y="83" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">0x1020..2F</text><rect x="584" y="58" width="120" height="40" rx="5" style="fill:var(--marker);fill-opacity:0.35;stroke:var(--r-causes);stroke-width:1.6"/><text x="644" y="83" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-causes)">0x1030..3F (含x5)</text><text x="644" y="116" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--r-contrast)">第 4 拍才唤醒 CPU（干等 3 拍）</text><line x1="20" y1="130" x2="736" y2="130" style="stroke:var(--rule);stroke-width:1"/><text x="20" y="164" font-size="13.5" font-weight="bold" style="fill:var(--ok)">关键字优先</text><text x="20" y="182" font-size="12" style="fill:var(--ok)">+ 早重启转发</text><rect x="176" y="144" width="120" height="40" rx="5" style="fill:var(--ok);fill-opacity:0.18;stroke:var(--ok);stroke-width:2"/><text x="236" y="169" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">0x1030..3F (含x5)</text><rect x="312" y="144" width="120" height="40" rx="5" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.4;stroke-dasharray:4,3"/><text x="372" y="169" text-anchor="middle" font-size="12" style="fill:var(--ink)">0x1000..0F</text><rect x="448" y="144" width="120" height="40" rx="5" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.4;stroke-dasharray:4,3"/><text x="508" y="169" text-anchor="middle" font-size="12" style="fill:var(--ink)">0x1010..1F</text><rect x="584" y="144" width="120" height="40" rx="5" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.4;stroke-dasharray:4,3"/><text x="644" y="169" text-anchor="middle" font-size="12" style="fill:var(--ink)">0x1020..2F</text><path d="M 236 184 V 210" style="fill:none;stroke:var(--ok);stroke-width:2.4" marker-end="url(#arr-ok)"/><text x="236" y="228" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">第 1 拍立刻转发给 CPU！</text><text x="236" y="244" text-anchor="middle" font-size="11.5" style="fill:var(--ink-2)">流水线马上恢复执行</text><path d="M 314 192 V 202 H 702 V 192" style="fill:none;stroke:var(--accent);stroke-width:1.5"/><text x="508" y="224" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--accent)">LFB 后台继续收完其余 48B</text><text x="508" y="242" text-anchor="middle" font-size="11.5" style="fill:var(--ink-2)">全部到齐后再整行写入 L1 SRAM</text></g></svg>
<!-- vl-svg-end -->
