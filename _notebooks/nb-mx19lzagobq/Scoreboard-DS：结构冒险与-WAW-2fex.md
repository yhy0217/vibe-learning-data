---
id: nmxlf8oyo2fex
title: Scoreboard DS：结构冒险与 WAW
summary: 靠 DS 顺序检查 Busy 与 Register Status，从源头拦截结构冒险与 WAW。
tags: [ECE 320, Dynamic Scheduling, Scoreboard, WAW]
sourceTopic: mxlbkvy2h8q
sourceTitle: "Unit 11: Dynamic Scheduling"
sourceQa: mxldj37d1oyt
sourceThread: mxld0xygr0ve
createdAt: "2026-12-13T05:46:56.736Z"
updatedAt: "2026-12-13T05:46:56.736Z"
---

## 核心定位
**Dispatch（DS，派发阶段）**是 Scoreboard（记分牌）唯一的**顺序（In-Order）入场登记台**。它在指令刚进场时就一并检查硬件工位和目标寄存器的写权限，从源头挡住 **Structural Hazard（结构冒险）** 和 **WAW（Write-After-Write，写后写冒险）**。

## 结构骨架
把 DS 当成按顺序排队的「前台登记台」，指令进场必须同时过两道安检：

1. **查 `Busy` 位 → 挡 Structural Hazard（结构冒险）**
   - **机制**：每个 **FU（Functional Unit，功能单元）** 都是指令的专属工位。
   - **生命周期**：DS 进场领走 FU 时置 `Busy = 1` → 贯穿 `DS → IS → EX → WB` 全程独占 → 直到 WB 写回完成才清 `0` 腾位。
   - **结果**：新指令进门看一眼目标 FU 的 `Busy` 是 `0` 还是 `1` 就一锤定音，进场后不会再和别人抢这个 FU。

2. **查 `Register Status`（寄存器状态表）→ 挡 WAW（写后写冒险）**
   - **机制**：`Register Status` 像「写权限登记簿」，每个目的寄存器（如 `f4`）后面**只留一个格子**，记录当前正在写它的生产者 FU（如 `FP1`）。
   - **顺序拦停**：指令按顺序过 DS。老指令先占了 `f4` 的格子并填上 `FP1`；后续新指令就算别的同类 FU（如 `FP2`）空着，只要发现 `f4` 格子非空，就会直接被**拦在 DS 门外**，直到 `FP1` 完成 WB 并清空格子才放行。
   - **连锁保证**：正因同一时刻最多只有**唯一一个** FU 在写同一个寄存器，`Register Status` 每个寄存器存单个标签就绝对够用，WB 清 `0` 时也绝不会误伤别的新指令。

## 关键权衡（Tradeoffs）
| 维度 | Scoreboard（DS 直接拦停 WAW） | 工程直觉 |
| :--- | :--- | :--- |
| **硬件复杂度** | 低：`Register Status` 每寄存器只需 1 个 FU 标签，无需额外重命名硬件 | 结构简单、控制逻辑直观 |
| **并行度** | 受限：即使有空闲 FU（如 `FP2`），遇 WAW 也只能卡在 DS 干等，且会挡住后续顺序派发 | 牺牲部分并行度换硬件精简 |

## 避坑与边界
- **有空闲 FU ≠ 能派发**：`FP2` 空着只代表没有 Structural Hazard；只要目标寄存器在 `Register Status` 里已被 `FP1` 占位，新指令仍会因 WAW 被卡在 DS。
- **FU 不是算完（EX）就释放**：在 Scoreboard 中，FU 从 DS 一直占到 **WB 写回完成**才清 `Busy`，所以 DS 查一次 `Busy` 就能保全程不撞车。
- **为什么 WB 清 `Register Status` 不会清错人？** 不是靠事后校验，而是靠 **DS 从源头禁止一格多写**——场上本来就只可能有一个生产者 FU。

## 10 秒自测
1. 为什么 `Register Status` 每个寄存器只存一个 FU 编号就够用，且 WB 清 `0` 不会误伤新指令？
<details><summary>点击核对要点</summary>因为所有指令都按顺序（In-Order）过 DS。一旦某寄存器被老指令登记了 FU 编号，后续想写同一寄存器的新指令都会被拦在 DS 门外，直到老指令 WB 写回并清空格子，同一时刻最多只有一个写者。</details>

2. 为什么 Structural Hazard 只要在 DS 查一次 `Busy` 位就够了？
<details><summary>点击核对要点</summary>因为指令在 DS 领走 FU 时将 Busy 置 1，并在 DS → IS → EX → WB 全程独占该 FU，直到 WB 结束才清 0 释放，进场后不会再发生该 FU 的争抢。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 360" xmlns="http://www.w3.org/2000/svg"><defs><marker id="a-blue" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--accent)"/></marker><marker id="a-red" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--r-contrast)"/></marker><marker id="a-ok" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ok)"/></marker></defs><rect x="16" y="115" width="164" height="130" rx="10" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><text x="28" y="142" font-size="15" font-weight="bold" style="fill:var(--ink)">新指令到达 DS</text><text x="28" y="168" font-size="14" font-family="monospace" style="fill:var(--accent)">mulf f4, f0, f2</text><text x="28" y="196" font-size="14" style="fill:var(--ink-2)">想申请一个 FP 单元</text><text x="28" y="218" font-size="14" style="fill:var(--ink-2)">并且要往 f4 写结果</text><path d="M 180 165 L 198 165 L 198 94 L 216 94" style="fill:none;stroke:var(--accent);stroke-width:1.8" marker-end="url(#a-blue)"/><path d="M 180 195 L 198 195 L 198 266 L 216 266" style="fill:none;stroke:var(--accent);stroke-width:1.8" marker-end="url(#a-blue)"/><rect x="220" y="18" width="264" height="150" rx="10" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.6"/><text x="234" y="42" font-size="15" font-weight="bold" style="fill:var(--ink)">第一关：查 FU Status 表</text><text x="234" y="64" font-size="14" style="fill:var(--ink-2)">看所需功能单元的 Busy 位</text><rect x="234" y="76" width="236" height="26" rx="5" style="fill:var(--paper);stroke:var(--rule);stroke-width:1"/><text x="244" y="94" font-size="14" style="fill:var(--ink-2)">FP1：Busy 为 1（老指令占着）</text><rect x="234" y="107" width="236" height="26" rx="5" style="fill:var(--ok);fill-opacity:0.14;stroke:var(--ok);stroke-width:1"/><text x="244" y="125" font-size="14" font-weight="bold" style="fill:var(--ink)">FP2：Busy 为 0（工位空闲）</text><text x="234" y="155" font-size="14" font-weight="bold" style="fill:var(--ok)">有空工位，无结构冒险，通过</text><rect x="220" y="190" width="264" height="152" rx="10" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.6"/><text x="234" y="214" font-size="15" font-weight="bold" style="fill:var(--ink)">第二关：查 Register Status 表</text><text x="234" y="236" font-size="14" style="fill:var(--ink-2)">看目的寄存器 f4 有没有人在写</text><rect x="234" y="248" width="236" height="26" rx="5" style="fill:var(--paper);stroke:var(--rule);stroke-width:1"/><text x="244" y="266" font-size="14" style="fill:var(--ink-2)">f0：标签为 0（没人要写它）</text><rect x="234" y="279" width="236" height="26" rx="5" style="fill:var(--r-contrast);fill-opacity:0.14;stroke:var(--r-contrast);stroke-width:1"/><text x="244" y="297" font-size="14" font-weight="bold" style="fill:var(--r-contrast)">f4：标签为 FP1（已被占用）</text><text x="234" y="328" font-size="14" font-weight="bold" style="fill:var(--r-contrast)">发生 WAW 冒险，拦在门外！</text><path d="M 484 94 L 503 94 L 503 155 L 518 155" style="fill:none;stroke:var(--ok);stroke-width:1.6;stroke-dasharray:4 3" marker-end="url(#a-ok)"/><path d="M 484 266 L 503 266 L 503 195 L 518 195" style="fill:none;stroke:var(--r-contrast);stroke-width:2" marker-end="url(#a-red)"/><rect x="522" y="78" width="182" height="204" rx="10" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.6"/><text x="534" y="104" font-size="15" font-weight="bold" style="fill:var(--r-contrast)">结果：停在 DS 等待</text><text x="534" y="132" font-size="14" style="fill:var(--ink)">虽然 FP2 空着，</text><text x="534" y="154" font-size="14" style="fill:var(--ink)">但新指令不准进场。</text><text x="534" y="182" font-size="14" style="fill:var(--ink-2)">必须等 FP1 做完 WB、</text><text x="534" y="204" font-size="14" style="fill:var(--ink-2)">清空 f4 标签后才放行。</text><rect x="532" y="222" width="162" height="46" rx="6" style="fill:var(--marker);fill-opacity:0.35;stroke:var(--r-causes);stroke-width:1.2"/><text x="542" y="242" font-size="14" font-weight="bold" style="fill:var(--ink)">因此同一时刻最多</text><text x="542" y="260" font-size="14" font-weight="bold" style="fill:var(--ink)">只有 1 个 FU 写 f4</text></svg>
<!-- vl-svg-end -->
