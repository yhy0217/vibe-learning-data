---
id: nmy0frxb1criw
title: Design Doc 写作、决策推进与跨团队对齐方法论
summary: 做方案评审别摊平中立选项，应明确亮出有证据支撑的默认推荐并配截止时间推动收敛；文档细粒度需在“防过时”与“留设计意图”间取舍；遇到历史归属争议时促成 Owner 对齐而非自己硬扛。
tags: [Design Doc, Technical Leadership, 跨团队对齐, 架构决策, Ben Cassell]
sourceTopic: mxf0cv6mk8k
sourceTitle: Ben Cassell Slack 工程交流沉淀
createdAt: "2026-12-23T17:58:26.653Z"
updatedAt: "2026-12-23T17:58:26.653Z"
---

## 核心定位

写 Design Doc 的目的不是把所有可能方案罗列成百科全书，而是**高效收敛团队共识、扫清实现障碍**。推进复杂跨团队项目时，清晰的立场表达、克制的文档维护以及正确的对齐顺序，往往比技术本身更决定项目进度。

## 结构骨架

- **鲜明立场驱动收敛（Opinionated Default + Considered Alternatives）**：
  - 既然你已经做过数据调研和权衡分析，就在决策表里**明确选出你认为最强的方案作为默认推荐（Recommended Default）**，把其他方案定位为“已评估但暂不采纳的备选（Considered Alternatives）”。
  - 用 **Forcing Function（倒逼收敛句式）** 推进结论：*“这是我目前推荐的方案，如果在 X 时间前没有异议，我就按这个往下推。”*
  - **边界校准**：在自己团队拥有所有权的代码域里可以果断使用；在跨团队/别人拥有的服务里要更温和，先拿到核心 Owner 的确认。
- **文档细粒度的核心张力（Specificity vs. Staleness）**：
  - **留白派观点**：写得过细（把每个字段和实现细节都钉死在文档里）会导致代码一演进文档就大面积过期（stale docs）。
  - **详尽派反方价值**：把初始数据模型和字段用途落到纸面，即使最终实现略有偏差，也能作为珍贵的**历史设计意图（Historical Design Intent）**留给后人看。
  - **实战策略**：顺应核心评审人的阅读偏好，关键数据模型与决策表写扎实，但正文保持简洁可扫读（glanceable）；大改版时**直接用更清晰的 V2 替换/合并 V1**，别让评审人在两份文档之间来回跳。
- **应对跨团队历史争议与需求膨胀**：
  - **不越位调解历史归属权**：当不同团队对“表/逻辑该放哪个微服务”有历史包袱与强烈情绪时，工程师（尤其是新人）的职责不是替他们裁决，而是客观摆出利弊、帮相关 Owner 约一个短会（putting a time on the calendar）促成拍板，然后坦然按最终结论落地。
  - **先内部对齐、再跨团队对齐**：先跟本域关键评审人达成一致，再去敲外部团队（如 `#service-catalogs`）的门，避免带着未收敛的草稿分散外部注意力。
  - **正确性优先于速度，如实校准预期**：范围膨胀时坚持 *“Getting it right is more important than getting it done quickly”*；如果项目正在稳步合并代码、只是因为范围重估调整了日期，不必草率标成 “At Risk”，如实同步新时间线即可。

## 关键权衡（Tradeoffs）

| 文档 / 沟通策略 | 优点 | 风险 / 适用条件 |
| :--- | :--- | :--- |
| **纯中立罗列 Option 1/2/3** | 看似客观不得罪人 | 评审容易发散拖延，没人拍板 |
| **明确 Default + 备选 + 截止时间** | 极大加速决策收敛，展现 Ownership | 跨团队区域需语气更柔和，留出真正讨论空间 |
| **文档高抽象 vs 细化到字段** | 高抽象不易过时；细化留存设计意图 | 面向大局放 Section 0 决策表，细节折叠或按评审人需要补充 |

## 避坑与边界

- **别把 V1 和 V2 长期并存**：保留旧版正文会让新进来的评审人读晕；真要保留历史评论，把 V1 折叠归档到文末即可。
- **项目周报别混淆“延期”和“失控”**：范围变化导致的合理排期调整，只要核心架构已对齐且代码开始合入，就属于正常推进。

## Ben 原话与实战出处

> “IMO the best way to approach these kind of things is to select what you feel is the strongest option, given the evidence and present that as the ‘default’ with the other options aligned more as ‘alternatives’ that you’ve considered (and likely ruled out)... ‘Here’s what I’m planning to do, if I don’t hear any alternatives before XYZ time then I will go forward with it!’” — `dm-D0C8EUEQSH5.md` (2026-11-18)

> “My experience is that over-specificity just leads to eventually having a bunch of stale documents... The counterpoint to my stance is that listing it all explicitly can help show initial design intent around how the fields were supposed to be used, and that’s useful historical design knowledge.” — `dm-D0C8EUEQSH5.md` (2026-11-06)

> “Getting it right is more important than getting it done quickly!” — `dm-D0C8EUEQSH5.md` (2026-12-07)

## 10 秒自测

1. 为什么在 Design Doc 里明确标出“推荐方案”比中立列出三个选项更容易推动评审收敛？在跨团队场景下语气要怎么调整？
2. 面对两个团队关于“表应该放哪个服务”的历史争论，作为项目执行者最高效的处理方式是什么？
