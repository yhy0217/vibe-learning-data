---
id: nmxi486c2rnrp
title: Predicate Pushdown（谓词下推）与过滤分层
summary: 将过滤条件尽量下推到数据源层，避免为低选择率数据支付全链路的读盘、序列化与网络成本，同时兼顾服务解耦。
tags: [系统架构, Predicate Pushdown, 数据同步, 服务边界]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxi43fd9v4g5
sourceThread: mxi3l3pergtt
createdAt: "2026-12-10T22:15:18.290Z"
updatedAt: "2026-12-10T22:15:18.290Z"
---

## 核心定位
- **本质**：**Predicate Pushdown（谓词下推）**——能早扔的垃圾，绝不扛过整条链路到终点再扔。
- **解决的瓶颈**：当目标数据占比极低（低 **Selectivity / 选择率**，如 `< 0.1%`）时，若在下游消费端才过滤，整条链路会白白为 99.9% 的无效数据支付**读盘（Disk I/O）+ 序列化 + 网络/队列传输**成本。

## 结构骨架
跨服务数据同步中，推荐采用 **Two-Layer Filtering（两层过滤分工）**，兼顾性能与服务解耦：
- **Source / Upstream Layer（源头粗筛）**：
  - 只接受**领域无关的通用中性条件**（如 `tenant_id = ? AND deleted = false`），直接下推到源库索引层（Index Scan）。
  - 上游无需理解下游业务语义，只负责在源头大幅削减无效数据量。
- **Transport Layer（传输层）**：
  - 只搬运粗筛后的候选集，避免挤占网络带宽、消息队列（MQ）配额与反序列化 CPU。
- **Caller / Downstream Layer（下游精筛兜底）**：
  - 在内存中执行强业务绑定的过滤逻辑（如白名单/灰度判断、业务状态机、字段级 Diff 过滤）。
  - 保证业务规则完全收敛在下游服务内部，不向上游泄露。

## 关键权衡（Tradeoffs）
决定过滤放上游还是下游，本质是在算**过滤发生前，谁为读盘与传输买了单**：

| 场景模式 | 触发成本模型 | 推荐过滤位置 | 核心原因 |
| :--- | :--- | :--- | :--- |
| **Passive Stream（被动旁听实时流）** | 上游**本来就要**向公共队列广播变更 | **Downstream（下游内存过滤）** | 上游无额外读盘与发送开销，下游顺手丢弃几乎免费 |
| **Active Backfill（主动存量回填）** | 存量数据静卧硬盘，**为本次请求现读现发** | **Upstream（下推到源库索引）** | 不下推等于把全库搬上卡车运到门口再扔掉，I/O 与传输成本爆炸 |

## 避坑与边界
- **把「旁听流」和「主动回填」混成同一种成本模型**：看到实时同步在下游过滤很省事，就照搬到存量 Backfill 上，结果触发全量搬运与队列雪崩。
- **担心破坏 Service Boundary（服务边界）而拒绝下推**：不需要让上游懂下游业务；只要把业务需求翻译成上游已有的**中性索引字段**（如分区键、ID、软删标记、时间范围）传过去，就能既下推又解耦。
- **无索引字段盲目下推**：若下推条件在源库没有索引，源库仍会退化为全表扫描（Full Table Scan），虽省了网络带宽但可能拖垮源库，需确认索引覆盖并配合限流。

## 10 秒自测
1. **设计跨服务过滤逻辑前，最该先问哪一个问题来决定过滤放上游还是下游？**
<details><summary>点击核对要点</summary>先问：「这批数据原本就会流过来（Passive Stream），还是为了我这次请求才现查现发（Active Backfill）？」如果是现查现发且选择率低，必须尽量把中性条件做 Predicate Pushdown 到源库索引层。</details>

2. **把过滤条件推到上游，一定会让上游耦合下游业务逻辑吗？怎么避免？**
<details><summary>点击核对要点</summary>不会。用「两层分工」解耦：上游只按领域无关的中性维度（如分区键、软删标记）做粗筛，不关心背后的业务含义；真正的业务语义判断留在下游内存里精筛兜底。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 840 420" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr-bad" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--r-contrast)"/></marker><marker id="arr-ok" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ok)"/></marker></defs><rect x="16" y="12" width="808" height="188" rx="10" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.5;stroke-dasharray:6,4"/><text x="32" y="38" font-size="15.5" font-weight="bold" style="fill:var(--r-contrast)">做法 A：不在源头过滤，发到 shipping 侧再按业务扔掉（全链路白干活）</text><rect x="32" y="54" width="206" height="98" rx="8" style="fill:var(--sheet);stroke:var(--r-contrast);stroke-width:1.5"/><text x="135" y="82" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">catalogs 数据库</text><text x="135" y="106" text-anchor="middle" font-size="13.5" style="fill:var(--ink-2)">全表硬扫 5,800 万商品</text><text x="135" y="128" text-anchor="middle" font-size="13.5" style="fill:var(--r-contrast)">3.2 亿选项全读出来</text><line x1="238" y1="103" x2="322" y2="103" style="stroke:var(--r-contrast);stroke-width:5;stroke-dasharray:8,4" marker-end="url(#arr-bad)"/><text x="280" y="82" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">发 3.8 亿条</text><text x="280" y="126" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">耗时数小时</text><rect x="328" y="54" width="196" height="98" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.5"/><text x="426" y="82" text-anchor="middle" font-size="14.5" font-weight="bold" style="fill:var(--ink)">DirectEventPublisher</text><text x="426" y="106" text-anchor="middle" font-size="13.5" style="fill:var(--ink-2)">把全站旧数据序列化</text><text x="426" y="128" text-anchor="middle" font-size="13.5" style="fill:var(--r-contrast)">打爆网络与消息队列</text><line x1="524" y1="103" x2="598" y2="103" style="stroke:var(--r-contrast);stroke-width:5;stroke-dasharray:8,4" marker-end="url(#arr-bad)"/><text x="561" y="82" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">全量灌入</text><rect x="604" y="54" width="204" height="98" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.5"/><text x="706" y="82" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">shipping 消费者</text><text x="706" y="106" text-anchor="middle" font-size="13.5" style="fill:var(--ink-2)">拼命反序列化再判断</text><text x="706" y="128" text-anchor="middle" font-size="13.5" style="fill:var(--r-contrast)">扔掉 99.999%，留 50 条</text><text x="32" y="180" font-size="14" style="fill:var(--r-contrast)">后果：每新入驻 1 个品牌都要扫全站 3.8 亿行，源库 I/O、队列带宽和入驻耗时全部爆炸。</text><rect x="16" y="216" width="808" height="190" rx="10" style="fill:var(--paper);stroke:var(--ok);stroke-width:1.5"/><text x="32" y="242" font-size="15.5" font-weight="bold" style="fill:var(--ok)">做法 B：Predicate Pushdown（谓词下推）— 把过滤推到 catalogs 数据库索引层</text><rect x="32" y="258" width="206" height="98" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:2"/><text x="135" y="286" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">catalogs 数据库</text><text x="135" y="310" text-anchor="middle" font-size="13.5" font-weight="bold" style="fill:var(--ok)">走 brand_token 二级索引</text><text x="135" y="332" text-anchor="middle" font-size="13.5" style="fill:var(--ink-2)">直接挑出品牌 A 的 50 行</text><line x1="238" y1="307" x2="322" y2="307" style="stroke:var(--ok);stroke-width:2.5;stroke-dasharray:6,4" marker-end="url(#arr-ok)"/><text x="280" y="286" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ok)">只发 50 条</text><text x="280" y="330" text-anchor="middle" font-size="13" style="fill:var(--ink-2)">秒级完成</text><rect x="328" y="258" width="196" height="98" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.5"/><text x="426" y="286" text-anchor="middle" font-size="14.5" font-weight="bold" style="fill:var(--ink)">DirectEventPublisher</text><text x="426" y="310" text-anchor="middle" font-size="13.5" style="fill:var(--ink-2)">只序列化这 50 条事件</text><text x="426" y="332" text-anchor="middle" font-size="13.5" style="fill:var(--ok)">几乎零网络与队列开销</text><line x1="524" y1="307" x2="598" y2="307" style="stroke:var(--ok);stroke-width:2.5;stroke-dasharray:6,4" marker-end="url(#arr-ok)"/><text x="561" y="286" text-anchor="middle" font-size="13" font-weight="bold" style="fill:var(--ok)">精准投递</text><rect x="604" y="258" width="204" height="98" rx="8" style="fill:var(--sheet);stroke:var(--ink-3);stroke-width:1.5"/><text x="706" y="286" text-anchor="middle" font-size="15" font-weight="bold" style="fill:var(--ink)">shipping 消费者</text><text x="706" y="310" text-anchor="middle" font-size="13.5" style="fill:var(--ink-2)">收到的全是目标品牌</text><text x="706" y="332" text-anchor="middle" font-size="13.5" style="fill:var(--ok)">Gate 1/2 兜底后落盘</text><text x="32" y="384" font-size="14" style="fill:var(--ok)">收益：完全不碰其他 26 万个品牌，新品牌几秒完成播种，且 catalogs 仍无需感知 FBF 业务。</text></svg>
<!-- vl-svg-end -->
