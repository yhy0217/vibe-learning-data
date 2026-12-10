---
id: nmxgvk090gqfs
title: NOR Mask ROM 电路级结构与物理固化
summary: 通过光刻掩膜决定交叉点 NMOS 与 Bitline 的物理连接，以极高密度和组合逻辑速度固化片上控制表。
tags: [ECE 320, Datapath, Mask ROM, CMOS Circuit]
sourceTopic: mxbjd0hcwtp
sourceTitle: "Unit 4: datapath"
sourceQa: mxgvh01viq1m
sourceThread: mxgvaoc87jtm
createdAt: "2026-12-10T01:24:47.556Z"
updatedAt: "2026-12-10T01:24:47.556Z"
---

## 核心定位

**NOR Mask ROM（或非型掩膜只读存储器）**是 CPU 片上控制单元常用的只读存储结构，本质是一张「行是指令、列是控制信号」的晶体管网格。它通过出厂时的**物理连线有无**来固化 `0/1`，在牺牲可改写性的前提下，换取远超 SRAM 的存储密度与纳秒级的组合逻辑读取速度。

## 结构骨架

- **阵列拓扑**：横向为 **Wordline（字线，行）**，纵向为 **Bitline（位线，列）**，每个交叉点代表 1 bit。
- **读出机制（Wired-NOR 线或非）**：
  1. **Row Decoder（行译码器）** 拉高目标行 `Wordline`。
  2. **交叉点连有 NMOS**：NMOS 导通，直接将对应 `Bitline` 拉至 `GND` → 输出 `0`。
  3. **交叉点未连 NMOS**：无下拉通路，靠顶部 **Pull-Up PMOS（弱上拉管）** 维持高电平 → 输出 `1`。
  4. 单条位线逻辑等价于多输入或非门：$\text{BL} = \overline{\text{WL}_a + \text{WL}_b + \dots}$（若需「有管=1」，在位线底端加 **Inverter（反相器）** 翻转极性即可）。
- **物理「刻死」实现（Photomask 光刻掩膜编程）**：
  - 理想模型：在掩膜层直接决定交叉点是否制作 NMOS。
  - 工业量产方案——**Contact / Via Mask Programming（金属接触孔/通孔编程）**：底层硅片每个交叉点都铺满相同 NMOS，仅在最后的金属层用**单张 Contact/Via 掩膜**决定哪个 NMOS 的漏极（Drain）打孔接入 `Bitline`。
- **上拉电路演进**：
  - **Pseudo-NMOS（伪 NMOS）**：顶部 PMOS 常微弱导通，结构简单但存在静态功耗。
  - **Precharge PMOS（动态预充电）**：由时钟 `CLK` 控制——前半拍拉高所有 `Bitline` 后关断 PMOS，后半拍开启 `Wordline` 放电读出，消除直流漏电。

## 关键权衡（Tradeoffs）

| 维度 | NOR Mask ROM | SRAM | 工程取舍 |
| :--- | :--- | :--- | :--- |
| **单元面积** | 最多 **1 颗 NMOS / bit**（存 `1` 可 0 颗） | **6 颗晶体管（6T） / bit** | 极高密度，适合大规模固定微码/控制表 |
| **读取延迟** | 纯组合逻辑级（几个门延迟，ns 级） | 需感测放大等读出路径 | 极快，无需复杂擦写/电荷感应电路 |
| **可修改性** | **出厂固化，不可更改**（断电不丢） | 随时可读写（断电丢失） | 发现 Bug 必须改掩膜重新流片 |
| **改版成本** | 底层重做极贵；**Contact/Via 编程**仅重做单张金属掩膜 | 软件/微码可现场更新 | 工业界用后道金属孔编程压低改版成本与周期 |

## 避坑与边界

1. **不是「存电荷」，而是「物理结构即数据」**：Mask ROM 里的 `0/1` 不靠电子或电容维持，而是由芯片里**有没有那颗晶体管 / 有没有那根金属通孔**决定，因此天然非易失且无法电改写。
2. **极性容易想反**：基础 NOR ROM 中，交叉点**有连接 = 下拉到地 = `0`**，**没连接 = 上拉维持 = `1`**；并非「有管子就是 1」（除非底端显式接了反相器）。
3. **别把 Pseudo-NMOS 当成低功耗芯片的真实上拉**：教学示意图常画常开 PMOS 便于理解，但当下方 NMOS 导通拉低 `Bitline` 时会形成 `VDD → GND` 持续通路（静态功耗）；真实低功耗 CPU 会改用时钟控 **Precharge PMOS**。

## 10 秒自测

1. **为什么工业界量产 Mask ROM 时，宁愿每个格子都铺满 NMOS，也不在底层直接省掉存 `1` 位置的晶体管？**
2. **为什么 Pseudo-NMOS 结构的 NOR ROM 会产生静态功耗？Precharge PMOS 是怎么消除它的？**

<details><summary>点击核对要点</summary>

1. **压低改版成本与周期**：芯片有几十层掩膜，若在底层硅片决定是否放 NMOS，一旦 ROM 内容有 Bug 几乎要重做全部掩膜；全铺满后改用 **Contact / Via Mask Programming**，改表只需重做**最后单张金属孔掩膜**。
2. **分拍错开导通**：Pseudo-NMOS 顶部 PMOS 常开，下方 NMOS 导通输出 `0` 时 `VDD` 到 `GND` 直通产生持续漏电流；**Precharge PMOS** 利用时钟分两拍——前半拍预充电到 `1` 后**关断上拉 PMOS**，后半拍再打开 `Wordline` 放电，彻底切断直流通路。

</details>
