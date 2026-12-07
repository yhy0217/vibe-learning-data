---
id: nmxapdia3wdky
title: TLB、CAM 与硬件页表遍历（MMU）
summary: 拆解核内 MMU 如何通过 CAM 并发查 TLB、用硬件 FSM 遍历页表并回填，以及与 Cache 层的解耦机制。
tags: [ECE 320, MMU, TLB, CAM, 虚拟内存]
sourceTopic: mx0yus8ao10
sourceTitle: CPU 延迟与吞吐优化原理
sourceQa: mxaoycwx1mxd
sourceThread: mx57abouuvo6
createdAt: "2026-12-05T17:45:09.579Z"
updatedAt: "2026-12-05T17:45:09.579Z"
---

## 核心定位

**MMU（内存管理单元）**负责将 **VA（虚拟地址）**翻译为 **PA（物理地址）**，解决虚拟内存地址映射的延迟瓶颈。其核心架构原则是**接口解耦**：MMU 只负责产出主存 DRAM 的物理门牌号，完全不感知目标数据此刻位于 L1、L2、L3 还是片外 DRAM。

## 结构骨架

- **TLB Hit 路径（独立 CAM 单周期并发查找）**
  - **CAM（Content-Addressable Memory，内容寻址存储器）**：每一行都焊死一排由 XNOR 门组成的硬件 **Comparator（比较器）**。
  - 查找流：`VPN（虚拟页号）` 通过导线同时广播给所有行 $\rightarrow$ 单周期全行并发比对 $\rightarrow$ 命中行拉高开关，直接输出对应行的 `PPN（物理页号）`。
- **TLB Miss 路径（Hardware Page Table Walker，硬件页表遍历器）**
  - 本质：一块硬连线的 **FSM（Finite State Machine，有限状态机）** 电路，按固定状态循环查表。
  - 以 **RISC-V Sv32（两级页表）** 为例，32 位 VA 硬切为 `[VPN1 (10b) | VPN0 (10b) | Page Offset (12b)]`（x86-64 四级页表同理，多循环两轮）：
    1. **State 1（一级查表）**：读核内 `satp`（x86 为 `CR3`）拿到根物理地址 `Root_PA` $\rightarrow$ 纯硬件位移加法拼出 `Addr1 = Root_PA + VPN1 × 4` $\rightarrow$ 发给存储层次读回 4 字节 `PTE1`。
    2. **State 2（二级查表）**：校验 `PTE1` 的 Valid 位，提取二级基址 `L2_Base_PA` $\rightarrow$ 拼出 `Addr2 = L2_Base_PA + VPN0 × 4` $\rightarrow$ 再次发给存储层次读回 `PTE2`。
    3. **State 3（权限校验与回填）**：校验 `PTE2` 有效性与读/写/执行权限 $\rightarrow$ 按替换策略（如近似 LRU）选定 L1 TLB 槽位，拉通核内写入走线回填 `(VPN, PPN, ASID, 权限位)`。
- **与存储层次的边界**
  - 无论是正常取数据还是 Walker 读 PTE，MMU 统一输出 **PA** 交给存储层次，由 Cache 控制器按 `L1 → L2 → L3 → DRAM` 逐级检索副本。

## 关键权衡（Tradeoffs）

| 硬件结构 | 寻址方式 | 查找延迟 | 面积 / 功耗代价 | 典型定位 |
| :--- | :--- | :--- | :--- | :--- |
| **普通 SRAM** | 按编号寻址（先给行索引再读） | 需索引定位 | 低（存储密度高） | Cache Data Array、常规缓存 |
| **独立 CAM** | 按内容寻址（广播 Key 全行并行比对） | **1 周期**直出 | **高**（每行配 XNOR 比较器） | 小容量、极低延迟的 **L1 TLB** |

## 避坑与边界

- **MMU 不需要知道片内、片上还是片外**：物理地址永远指代主存 DRAM 的门牌号；L1/L2/L3 只是主存数据的副本中转站。地址翻译永远先在核内 MMU 完成，拿到 PA 后 MMU 即「下班」。
- **Page Table Walker 查表不一定要访问片外 DRAM**：Walker 拼出 PTE 物理地址后同样发给存储层次；若该页表项正好缓存在 L1/L2/L3，几拍即可返回，不必真正访问片外 DRAM。
- **无效或越权 PTE 不会回填**：Walker 在任意一级发现 `Valid = 0` 或权限不符时，会立即停手并拉高异常信号线，触发 **Page Fault（缺页异常）** 交由操作系统处理。

## 10 秒自测

1. 为什么数据明明可能在核外 L3 Cache 或片外 DRAM，地址翻译却始终只由核内 MMU 完成？
<details><summary>点击核对要点</summary>因为物理地址（PA）永远指向主存 DRAM 空间，Cache 只是主存副本。MMU 只负责把 VA 翻译成 PA 并输出，后续按 L1 → L2 → L3 → DRAM 逐级找副本全由存储层次的 Cache 控制器处理，两者彻底解耦。</details>

2. TLB Miss 时，Hardware Page Table Walker 是如何查表并完成回填的？
<details><summary>点击核对要点</summary>它是硬连线 FSM：从 `satp`/`CR3` 读取页表根物理地址，按各级 VPN 偏移算出 PTE 物理地址并交给存储层次（可命中 Cache）逐级读回 PTE；校验 Valid 位和权限通过后，按近似 LRU 选定 L1 TLB 槽位，直接写回 `(VPN, PPN, ASID, 权限位)`。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 720 412" xmlns="http://www.w3.org/2000/svg"><defs><marker id="ab" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L8,5 L0,9 z" style="fill:var(--accent)"/></marker><marker id="ag" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L8,5 L0,9 z" style="fill:var(--ok)"/></marker><marker id="ao" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L8,5 L0,9 z" style="fill:var(--r-causes)"/></marker><marker id="ak" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L8,5 L0,9 z" style="fill:var(--ink-2)"/></marker></defs><rect x="12" y="12" width="378" height="388" rx="12" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.8"/><text x="24" y="36" font-size="15" font-weight="bold" style="fill:var(--accent)">核内 MMU 电路（只管翻译，不管数据在哪一层）</text><rect x="24" y="48" width="354" height="168" rx="9" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.5"/><text x="34" y="68" font-size="13.5" font-weight="bold" style="fill:var(--ink)">L1 TLB：独立 CAM 比较阵列 + SRAM 输出阵列</text><rect x="32" y="108" width="70" height="50" rx="6" style="fill:var(--paper);stroke:var(--accent);stroke-width:1.4"/><text x="67" y="129" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">输入页号</text><text x="67" y="147" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--accent)">VPN 0x07</text><path d="M 102 133 L 116 133 M 116 96 L 116 170 M 116 96 L 128 96 M 116 133 L 128 133 M 116 170 L 128 170" style="fill:none;stroke:var(--accent);stroke-width:1.8"/><rect x="130" y="82" width="120" height="28" rx="5" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.2"/><text x="190" y="101" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">比较器：0x04 ≠</text><rect x="130" y="119" width="120" height="28" rx="5" style="fill:var(--sheet);stroke:var(--marker);stroke-width:2.5"/><text x="190" y="138" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ink)">比较器：0x07 ==</text><rect x="130" y="156" width="120" height="28" rx="5" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.2"/><text x="190" y="175" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">比较器：0x09 ≠</text><line x1="250" y1="133" x2="264" y2="133" style="stroke:var(--ok);stroke-width:2.2" marker-end="url(#ag)"/><rect x="266" y="82" width="102" height="28" rx="5" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.2"/><text x="317" y="101" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">PPN 0x8A</text><rect x="266" y="119" width="102" height="28" rx="5" style="fill:var(--sheet);stroke:var(--ok);stroke-width:2"/><text x="317" y="138" text-anchor="middle" font-size="12.5" font-weight="bold" style="fill:var(--ok)">PPN 0x3F 命中</text><rect x="266" y="156" width="102" height="28" rx="5" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.2"/><text x="317" y="175" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">PPN 0x1C</text><text x="34" y="205" font-size="12.5" style="fill:var(--ink-2)">所有行同一拍并行比对，匹配行立刻打开开关输出物理页号</text><rect x="24" y="238" width="354" height="150" rx="9" style="fill:var(--sheet);stroke:var(--r-causes);stroke-width:1.5"/><text x="34" y="259" font-size="13.5" font-weight="bold" style="fill:var(--r-causes)">Page Table Walker（硬连线状态机 FSM 电路）</text><rect x="34" y="272" width="118" height="50" rx="6" style="fill:var(--paper);stroke:var(--r-causes);stroke-width:1.3"/><text x="93" y="293" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">satp / CR3</text><text x="93" y="312" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">页表根物理地址</text><line x1="152" y1="297" x2="168" y2="297" style="stroke:var(--r-causes);stroke-width:1.8" marker-end="url(#ao)"/><rect x="170" y="272" width="198" height="50" rx="6" style="fill:var(--paper);stroke:var(--r-causes);stroke-width:1.3"/><text x="269" y="293" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ink)">状态机自动拼地址查表</text><text x="269" y="312" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">逐级发物理读请求拿页表项</text><text x="34" y="347" font-size="12.5" style="fill:var(--ink-2)">TLB Miss 时启动：拿到有效页表项后，挑一个旧槽位</text><text x="34" y="367" font-size="12.5" style="fill:var(--ink-2)">直接通过核内走线把新翻译写进 L1 TLB（回填）</text><line x1="298" y1="238" x2="298" y2="218" style="stroke:var(--ok);stroke-width:2.4" marker-end="url(#ag)"/><text x="306" y="233" font-size="12" font-weight="bold" style="fill:var(--ok)">回填写入</text><rect x="454" y="12" width="254" height="388" rx="12" style="fill:var(--paper);stroke:var(--ink-2);stroke-width:1.8"/><text x="466" y="36" font-size="14.5" font-weight="bold" style="fill:var(--ink)">存储层次（按物理门牌号找副本）</text><rect x="468" y="52" width="226" height="60" rx="8" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.4"/><text x="581" y="76" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">L1 Cache（Core 内）</text><text x="581" y="98" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">先问：你有这个门牌号副本吗？</text><line x1="581" y1="112" x2="581" y2="134" style="stroke:var(--ink-2);stroke-width:1.8" marker-end="url(#ak)"/><rect x="468" y="136" width="226" height="60" rx="8" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.4"/><text x="581" y="160" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">L2 Cache（Core 内）</text><text x="581" y="182" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">L1 没找到就往下问 L2</text><line x1="581" y1="196" x2="581" y2="218" style="stroke:var(--ink-2);stroke-width:1.8" marker-end="url(#ak)"/><rect x="468" y="220" width="226" height="60" rx="8" style="fill:var(--sheet);stroke:var(--ink-2);stroke-width:1.4"/><text x="581" y="244" text-anchor="middle" font-size="14" font-weight="bold" style="fill:var(--ink)">L3 Cache（片上共享）</text><text x="581" y="266" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">L2 没找到就去片上共享区找</text><line x1="581" y1="280" x2="581" y2="302" style="stroke:var(--ink-2);stroke-width:1.8" marker-end="url(#ak)"/><rect x="468" y="304" width="226" height="76" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.8"/><text x="581" y="330" text-anchor="middle" font-size="14.5" font-weight="bold" style="fill:var(--ink)">DRAM（片外主存）</text><text x="581" y="352" text-anchor="middle" font-size="12.5" style="fill:var(--ink-2)">所有物理门牌号的最终大本营</text><text x="581" y="370" text-anchor="middle" font-size="12" style="fill:var(--ink-2)">（数据与 Page Table 都在这里）</text><path d="M 378 133 L 422 133 L 422 82 L 464 82" style="fill:none;stroke:var(--ok);stroke-width:2.4" marker-end="url(#ag)"/><text x="422" y="73" text-anchor="middle" font-size="12" font-weight="bold" style="fill:var(--ok)">物理地址</text><line x1="378" y1="286" x2="450" y2="286" style="stroke:var(--r-causes);stroke-width:2.2" marker-end="url(#ao)"/><text x="420" y="278" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--r-causes)">查页表</text><line x1="452" y1="308" x2="380" y2="308" style="stroke:var(--r-causes);stroke-width:2.2" marker-end="url(#ao)"/><text x="420" y="325" text-anchor="middle" font-size="11.5" font-weight="bold" style="fill:var(--r-causes)">返回 PTE</text></svg>
<!-- vl-svg-end -->
