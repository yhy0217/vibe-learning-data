---
id: nmxi0dj401rkc
title: 事件回填：旁路直发 vs 共享 Pub/Sub
summary: 共享 Pub/Sub 总线做定向历史回填会误伤全站消费者，改用点对点 RPC 旁路直发可隔离爆炸半径并避免 Topic 泛滥。
tags: [分布式系统, Kafka, Event Backfill, 架构设计]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxhzdg2uiv8u
sourceThread: mxf0y9hd00a8
sourceSelection: "技术上 Kafka 当然能一对一：如果一条 Topic 底下只有唯一一个消费者组（Consumer Group）订阅，它就是点对点。\n但这里走的是全站共享的公共 Topic（Pub/Sub 广播模型）：ProductEvent、ProductOptionEvent 这几条流底下，同时挂着十几个不同的服务（search 建搜索索引、carts、shop-integration、shipping 等，每个服务是一个独立的 Consumer Group）。\nKafka 的硬规则：不同 Consumer Group 之间互不抢消息，而是各自完整消费一遍。只要你把 10 万条历史回填事件塞进公共 ProductEvent Topic，十几个毫不相干的服务都会被迫把这 10 万条旧数据全吃一遍，瞬间打爆全站队列甚至触发业务副作用；如果为了点对点给每个服务单独建一条回填 Topic，又会导致 Topic 泛滥。\n所以才用 DirectEventPublisher 旁路直发：不往公共 Kafka 大喇叭里喊，而是直接走 点对点 gRPC（EventBackfill.PostEvents） 敲门递给目标服务（shipping-worker），其他十几个服务完全无感。"
createdAt: "2026-12-10T20:27:29.664Z"
updatedAt: "2026-12-10T20:27:29.664Z"
---

## 核心定位

在**事件驱动架构（Event-Driven Architecture）**中，当只需要给**单个下游服务**补发海量历史数据（**Targeted Event Backfill，定向事件回填**）时，如果直接往全站共享的消息总线（如 Kafka）里灌数据，会引发**广播风暴（Fan-out Storm）**误伤其他无关服务。**旁路直发（Direct Point-to-Point Backfill）**的本质是：绕开公共广播通道，直接通过点对点 RPC 把历史事件精准喂给目标服务，把**爆炸半径（Blast Radius）**锁死在单一消费者内。

## 结构骨架

- **问题根源：Shared Pub/Sub Topic（共享发布/订阅主题）的广播规则**
  - Kafka 等消息队列的硬规则：同一个 Topic 下，不同 **Consumer Group（消费者组）** 之间互不抢消息，而是**各自完整消费一遍**。
  - 日常增量同步（1 个上游 -> $N$ 个下游，如搜索、购物车、物流）适合走共享 Topic；但定向回填（1 个上游 -> 1 个下游）往里灌 10 万条旧事件，会导致其余 $N-1$ 个无关服务被迫全量重吃，打爆队列甚至触发业务副作用（如重复发通知、错改状态）。
- **解法：Direct Event Publisher（旁路直发）数据流**
  1. **读取阶段**：回填任务（Backfill Job）按批次、限速从只读副本（Read Replica）捞取目标历史数据。
  2. **路由阶段**：不发布到公共 Kafka Topic，而是复用同一套事件格式（Event Schema），通过 **Point-to-Point RPC（如 gRPC）** 直接敲门推送给目标服务的回填入口。
  3. **消费阶段**：目标服务收到后，只投递给需要补数的新逻辑/新表（必要时配合排除名单屏蔽老消费者），并做好**幂等落盘（Idempotent Write）**。

## 关键权衡（Tradeoffs）

| 方案 | 爆炸半径（对其他服务的影响） | 运维与治理成本 | 适用场景 |
| :--- | :--- | :--- | :--- |
| **复用共享 Pub/Sub Topic** | **极高**：全站所有订阅该 Topic 的 Consumer Group 被迫重放 | 低（零新增通道） | 全站所有下游都需要重放的事件修复 |
| **按服务新建专用回填 Topic** | 低（单 Consumer Group 消费） | **高**：引发 **Topic Sprawl（主题泛滥）**，配额、权限、清理维护负担重 | 长期高频、需要队列削峰的一对一异步流 |
| **旁路直发（Direct gRPC Push）** | **极低**：点对点精准投递，其他服务完全无感 | 中（需下游暴露回填 RPC 接口，由上游调度器管限速与重试） | **偶发/按需的定向历史回填**（如新服务建表、单业务补数） |

## 避坑与边界

- **误区：以为「走 Kafka 就一定是广播，不能点对点」**
  - 技术上 Kafka 完全能一对一——只要一条 Topic 底下只有**唯一一个 Consumer Group** 订阅，它就是点对点。真正逼我们绕开 Kafka 的不是它做不到点对点，而是**现实中业务事件走的是共享公共 Topic**，而为了回填给每个服务单建一条私有 Topic 又会导致 **Topic Sprawl（主题泛滥）**。
- **限速与削峰的责任转移**
  - 绕过 Kafka 意味着失去了消息队列天然的**缓冲削峰（Buffering）**能力。旁路直发必须依赖上游回填调度器做好**分批（Batching）、限速（Rate Limiting）、重试与急停开关**，否则直接 RPC 猛推照样会把目标服务打挂。
- **乱序覆盖风险（旧数据盖掉新数据）**
  - 历史回填期间，线上实时增量事件仍在通过公共 Kafka 流入。目标服务的写入逻辑必须基于版本号或时间戳做**幂等与防回退校验（Idempotency & Version Guard）**，防止迟到的历史回填数据覆盖更新的实时状态。

## 10 秒自测

1. **为什么说「Kafka 技术上能一对一，但定向历史回填依然不该走 Kafka」？**
<details><summary>点击核对要点</summary>
生产环境的业务事件 Topic 通常是多服务共享的 Pub/Sub 广播流（每个服务一个独立 Consumer Group），往里塞回填数据会迫使所有无关服务重放一遍；而如果为每个需要回填的服务单独建一条私有 Topic，又会造成严重的 Topic 泛滥与治理负担。
</details>

2. **改用点对点 gRPC 旁路直发后，原本由 Kafka 承担的哪项能力消失了？该由谁补上？**
<details><summary>点击核对要点</summary>
失去了消息队列的异步缓冲与削峰能力。必须由上游的回填调度引擎补上分批、限速、退避重试和急停控制，同时下游消费端必须保证幂等与版本防覆盖。
</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 600 472"><defs><marker id="sa-b" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--accent)"/></marker><marker id="sa-o" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--r-causes)"/></marker><marker id="sa-g" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ok)"/></marker></defs><g><rect x="10" y="11" width="298" height="62" rx="9" data-step="1-1" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><rect x="14" y="15" width="290" height="54" rx="7" style="fill:var(--accent-soft);stroke:var(--accent)"/><text x="26" y="37" font-size="14" font-weight="bold" style="fill:var(--accent)">shipping：StartNamedEntityBackfill</text><text x="26" y="57" font-size="13" style="fill:var(--ink)">传 filterName + filterParamsJson（同步 RPC）</text></g><g data-say="1"><text x="322" y="32" font-size="14.5" style="fill:var(--ink)">新品牌入驻时，<tspan font-weight="bold">shipping</tspan> 同步下单：</text><text x="322" y="52" font-size="14.5" style="fill:var(--ink)">只报「菜名」和 Proto 参数 JSON，</text><text x="322" y="72" font-size="14.5" style="fill:var(--ink)">目标强制锁死为调用方自己。</text></g><g data-step="2"><line x1="159" y1="69" x2="159" y2="86" stroke-width="2" marker-end="url(#sa-b)" style="stroke:var(--accent)"/><rect x="10" y="85" width="298" height="64" rx="9" data-step="2-2" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><rect x="14" y="89" width="290" height="56" rx="7" style="fill:var(--sheet);stroke:var(--ink)"/><text x="26" y="111" font-size="14" font-weight="bold" style="fill:var(--ink)">catalogs：NamedEventBackfillFilter</text><text x="26" y="132" font-size="13" style="fill:var(--ink-2)">查 MapBinder 菜单本 → Proto 自动校验</text></g><g data-say="2"><text x="322" y="106" font-size="14.5" style="fill:var(--ink)"><tspan font-weight="bold">catalogs</tspan> 查菜单本找到对应过滤器，</text><text x="322" y="126" font-size="14.5" style="fill:var(--ink)">按 parametersClass 解码并自动校验，</text><text x="322" y="146" font-size="14.5" style="fill:var(--ink)">非法参数直接 400 拦在门外。</text></g><g data-step="3"><line x1="159" y1="145" x2="159" y2="162" stroke-width="2" marker-end="url(#sa-b)" style="stroke:var(--accent)"/><rect x="10" y="161" width="298" height="60" rx="9" data-step="3-3" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><rect x="14" y="165" width="290" height="52" rx="7" style="fill:var(--paper);stroke:var(--r-causes);stroke-width:1.8"/><text x="26" y="187" font-size="14" font-weight="bold" style="fill:var(--r-causes)">Backfila 调度平台</text><text x="26" y="206" font-size="13" style="fill:var(--ink-2)">分批推进 · 失败重试 · DB 限速 · UI 急停</text></g><g data-say="3"><text x="322" y="181" font-size="14.5" style="fill:var(--ink)">调 <tspan font-weight="bold">BackfilaManagementClient</tspan> 下单，</text><text x="322" y="201" font-size="14.5" style="fill:var(--ink)">catalogs 不自建 SQS 队列，</text><text x="322" y="221" font-size="14.5" style="fill:var(--ink)">把限速和急停全外包给 Backfila。</text></g><g data-step="4"><line x1="159" y1="217" x2="159" y2="234" stroke-width="2" stroke-dasharray="5,3" marker-end="url(#sa-o)" style="stroke:var(--r-causes)"/><rect x="10" y="233" width="298" height="64" rx="9" data-step="4-4" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><rect x="14" y="237" width="290" height="56" rx="7" style="fill:var(--accent-soft);stroke:var(--accent)"/><text x="26" y="259" font-size="13.5" font-weight="bold" style="fill:var(--accent)">TokenNamedPublishableEntityBackfill</text><text x="26" y="280" font-size="13" style="fill:var(--ink)">走索引只读 catalogs 从库（Read Replica）</text></g><g data-say="4"><text x="322" y="254" font-size="14.5" style="fill:var(--ink)">Backfila 按批回调执行器，</text><text x="322" y="274" font-size="14.5" style="fill:var(--ink)">只扫 <tspan font-weight="bold">Read Replica</tspan> 里匹配索引行，</text><text x="322" y="294" font-size="14.5" style="fill:var(--ink)">绝不扫全表、绝不打主库。</text></g><g data-step="5"><line x1="159" y1="293" x2="159" y2="310" stroke-width="2" stroke-dasharray="5,3" marker-end="url(#sa-o)" style="stroke:var(--r-causes)"/><rect x="10" y="309" width="298" height="64" rx="9" data-step="5-5" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><rect x="14" y="313" width="290" height="56" rx="7" style="fill:var(--sheet);stroke:var(--r-causes);stroke-width:1.8"/><text x="26" y="335" font-size="14" font-weight="bold" style="fill:var(--r-causes)">DirectEventPublisher 旁路直发</text><text x="26" y="356" font-size="13" style="fill:var(--ink-2)">点对点 gRPC（绕过公共 Kafka 大喇叭）</text></g><g data-say="5"><text x="322" y="330" font-size="14.5" style="fill:var(--ink)">通过 <tspan font-weight="bold">DirectEventPublisher</tspan> 旁路直发，</text><text x="322" y="350" font-size="14.5" style="fill:var(--ink)">点对点送给 shipping-worker，</text><text x="322" y="370" font-size="14.5" style="fill:var(--ink)">避免把全站 Kafka 订阅者全炸一遍。</text></g><g data-step="6"><line x1="159" y1="369" x2="159" y2="386" stroke-width="2" stroke-dasharray="5,3" marker-end="url(#sa-g)" style="stroke:var(--ok)"/><rect x="10" y="385" width="298" height="68" rx="9" data-step="6-6" style="fill:none;stroke:var(--marker);stroke-width:3.5"/><rect x="14" y="389" width="290" height="60" rx="7" style="fill:var(--sheet);stroke:var(--ok);stroke-width:2"/><text x="26" y="411" font-size="14" font-weight="bold" style="fill:var(--ok)">shipping 收货口 → 6 张 CRDB 副本表</text><text x="26" y="432" font-size="13" style="fill:var(--ink)">屏蔽老消费者 + source_version 幂等落盘</text></g><g data-say="6"><text x="322" y="406" font-size="14.5" style="fill:var(--ink)"><tspan font-weight="bold">EventConsumerRouter</tspan> 按排除名单</text><text x="322" y="426" font-size="14.5" style="fill:var(--ink)">跳过老的 ShipBob 推送消费者，</text><text x="322" y="446" font-size="14.5" style="fill:var(--ink)">只让 Hop 1 按版本号幂等写进本地库。</text></g></svg>
<!-- vl-svg-end -->
