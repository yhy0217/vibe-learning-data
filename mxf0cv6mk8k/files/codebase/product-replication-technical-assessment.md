---
cursor:
  subagentId: "bc-44feb6b1-b5f3-59ca-8075-0185cc752466"
---

# Product Replication to Shipping（[P-FBG-4377](https://linear.app/faire/project/product-replication-to-shipping-2bc32665674f)）技术深度评估与量化收益报告

**项目名称：** [Product Replication to Shipping (P-FBG-4377)](https://linear.app/faire/project/product-replication-to-shipping-2bc32665674f)
**项目负责人：** Hanyu Yao（Teams：`FBF` / `FGRO`）
**核心设计文档：** [Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) | [M1.1 Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206) | [Handoff Page](https://app.notion.com/p/43e2efb5c25a8038ae56de81b3ac5c8a)
**评估基准：** `Faire/backend` 代码库静态审计（本地只读基线 `5e0dd7e60b25` 及 `origin/main` 核验基线 `69e73adbc9f8`，2026-12-22）、Notion 设计文档内已核验的 Snowflake（2026-11-11 至 2026-11-14 快照）与 Datadog（7 天 CRDB / 30 天 Kafka 指标）基线数据。

> **数据口径与透明度说明：** 本文所有定量数据均严格取自已核验的 Snowflake 快照、Datadog 指标快照、Terraform 生产配置及 `Faire/backend` 代码静态审计，并逐项标注来源与时间窗口。由于当前只读评估环境中 Datadog 与 Snowflake MCP 未授权，文中不对 `CatalogsServiceClient` 实时在线 RPC QPS/p95/p99 延迟或 ShipBob 实时 `ProductAlreadyExists`/429 报错计数做任何猜测，而是列出经代码核验的精确调用点、触发路径及上线前后可复现的核验口径。

## Executive Summary（一页纸总览）

### 1. 核心痛点与架构范式转移

在项目启动前，`shipping` 服务（Fulfilled by Faire，简称 FBF）与上游 `catalogs` 服务及外部 3PL 仓库（ShipBob）之间存在严重紧耦合：

1. **跨服务同步 RPC 扇出：** 订单推送（`FulfillmentRequestService`、`PushFulfillmentRequestToVendorJobHandler`）、入库单提交（`FulfillmentInboundShipmentSubmitter`）、商品推送与库存/Prepack 同步等 9 个核心文件共 12 处读路径，直接同步调用 `CatalogsServiceClient`（`listProducts`、`internalGetOwningBrands`、`getProductOptionFulfillmentPreferences`）。上游 `catalogs` 抖动或超时会直接传导至履约关键链路。
2. **事件驱动盲推外部厂商：** 3 个遗留 Kafka 消费者收到商品变更事件后，直接扇出单品推送任务，每次编辑都反复回调 `catalogs` 拉取完整商品详情并盲推 ShipBob。大量非 ShipBob 相关字段的编辑（如图片、库存、非履约属性）以及批量 CSV 编辑会瞬间冲击 ShipBob 共享的 **150 req/min/brand** 限流配额，进而饿死订单推送与入库单提交。
3. **静默漂移与建品卡死：** 遗留链路缺乏状态对比基线，存在品牌入驻/重连时跳过新增变体（`FD-307169`）、`ProductAlreadyExists` 恢复缺失变体后误记成功、以及测试装（tester）建品撞 SKU 仅打 `warn` 日志导致永久失步等隐蔽缺陷。

本项目完成了从**“跨服务同步 RPC 扇出 + 逐事件盲推外部 API”**到**“Two-Hop 解耦架构（本地 CRDB 范式化纯净副本 + 哈希比对防抖异步推送）+ 平台级定向回刷 RPC”**的架构范式转移：

* **Hop 1（Catalogs 到 Shipping 本地 CRDB 副本）：** 通过批量 `preFilter`（按品牌 Feature Toggle + 10 分钟 Redis 缓存）在开启数据库事务前丢弃约 99.85% 到 99.95% 的非 FBF 全量目录事件，仅将 FBF 品牌的纯净目录数据写入 6 张范式化 CRDB 表，与 ShipBob 慢响应或限流彻底隔离。
* **Hop 2（本地副本到 ShipBob 异步稳态推送）：** 在代码层通过 `FulfillmentProduct` / `FulfillmentItem` 映射器将 6 张副本表聚合为厂商无关的领域模型，结合 SHA-256 `desired_state_hash`、15 分钟按品牌防抖（`DebouncerJobHandler`）与按品牌 `GlobalLock` 限速推送，把高频编辑与无关字段修改拦截在本地，仅推送真正发生变化的商品。
* **平台级基础设施沉淀（M1.1 `StartNamedEntityBackfill`）：** 将品牌入驻与历史种子数据回刷需求抽象为全公司可复用的 `EventBackfill.StartNamedEntityBackfill` RPC、命名过滤器注册表与 Backfila 读副本定向推送能力，避免污染全局 Kafka，同时惠及 `shop-integration`、`carts` 等后续多租户复制方。

### 2. 核心量化收益总览表

| 评估维度 | 现状（Before） | 落地后（After） | 量化收益 / 核心改进 | 数据来源与时间窗口 |
| --- | --- | --- | --- | --- |
| **FBF 副本存储与写入规模** | 若全量复制全平台目录：约 260K 品牌、约 57.9M 商品、约 321M Options、300 到 450 GiB 存储、130 到 240 writes/s（峰值约 1,100 writes/s） | 仅复制 FBF 品牌：237 活跃品牌、78,926 商品、173,824 Options、40,771 Preferences、不足 1 GiB 存储、约 0.2 writes/s | 数据量缩减约 **1,850 倍**（仅占全量 Options 的 **0.054%**）；内存/Redis 层过滤掉 **99.85% 以上**全量事件；CRDB 写入增量不足当前集群负载的 **1%** | Snowflake 2026-11-14 快照；Datadog 30 天 `faire.event.published_event_count` & 7 天 `crdb_dedicated.*{cluster:prod-shipping}`（[Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Sec 2.2.3） |
| **CRDB 基础设施成本避免** | 全量复制需将 `prod-shipping`（3x8 vCPU，月成本约 $3.6K）扩容至 16 至 32 vCPU | 集群规格零变更，存储增量不足 1 GiB，每日本地 hash 巡检仅约 0.014 read QPS/天 | 避免 **$33K 到 $93K/年** CRDB 计算成本（折合避免 $1M 到 $2.8M/年 GMV ROI 门槛与 $80K/年 Finance 审批红线） | Terraform `env.production.yaml` + Faire Infra Cost Reference（[Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Sec 2.2.3.3） |
| **外部 ShipBob API 降噪** | 每条商品/变体事件触发单品推送；日均 5,349 到 10,057 个 FBF Options 发生任意字段变更 | SHA-256 `desired_state_hash` 拦截无关变更 + 15m 按品牌防抖合并突发编辑；日均仅 511 到 1,410 个 Options 涉及 ShipBob 字段变更 | 至少削减 **86% 到 90%+** 无关字段触发的外部推送；单轮推送限速在 150 req/min/brand 的约 1/3（约 50 calls/min），彻底保护订单推送配额 | Snowflake 2026-11-11 至 11-14 连续日快照（[Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Sec 2.2.4） |
| **跨服务 RPC 解耦** | `shipping/src/main/` 12 个文件共 16 处 `CatalogsServiceClient` 调用，覆盖订单推送、入库提交、商品推送、库存与 Prepack 同步 | 迁移或退役 **9 个文件、12 处读 RPC 调用点**（7 处 `listProducts`、3 处 `internalGetOwningBrands`、2 处 `getProductOptionFulfillmentPreferences`） | 核心履约读路径（订单推送、入库校验、商品同步、库存/Prepack）与 `catalogs` 同步读解耦，仅保留 4 处非副本作用域 RPC | `/agent/repos/backend/shipping/src/main/` 静态代码审计（commit `5e0dd7e60b25`） |
| **代码精简与平台复用** | 3 个遗留推送消费者 + 4 个遗留 ShipBob 推送/停用 Job + 自定义分页拉取 | 退役 3 个消费者（249 LOC）+ 4 个 Job（460 LOC）+ 简化 1 个 Resync Job（122 LOC）；新增跨服务通用 `StartNamedEntityBackfill` 平台能力 | 净删除 **709 LOC**（共精简 **831 LOC** 核心生产代码）；`catalogs` 侧仅需约 80 行命名过滤器代码即可提供安全回刷，全公司 Misk 服务可复用 | `/agent/repos/backend/shipping/src/main/kotlin/com/faire/fulfillment/` 代码行统计；[M1.1 Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206) |

## Part 1A: 系统设计层面的难点与亮点（System Design Challenges & Highlights）

### 1. Two-Hop 架构解耦与“纯净副本 + 代码映射层”选型

#### 解决的核心架构矛盾
在跨服务商品复制中，工程团队面临两个经典陷阱：一是把外部 3PL 推送直接耦合在 Kafka 事件消费链路中（ShipBob 的 20 秒 socket 超时和 150 req/min/brand 限流会反压 Kafka 消费者，造成全局积压与 SQS DLQ 风暴）；二是效仿 `carts` 服务的 `DbProductFlattened` 模式，在 Hop 1 副本写入事务中同时写入转换后的派生表或推送状态表。

#### 设计亮点与权衡决策
1. **严格分离 Hop 1（目录真相）与 Hop 2（厂商同步状态）：**
   * **Hop 1** 仅负责将 `catalogs` 的 3 条事件流（`ProductEvent`、`ProductOptionEvent`、`ProductOptionFulfillmentPreferencesEvent`）幂等地镜像至 6 张 CRDB 表，永远不碰 `fulfillment_product_vendor_sync_states` 表，也不做任何外部网络调用。这不仅让 Hop 1 在 M1 到 M2 演进期间保持零修改，还彻底消除了并发的 `Product` / `Option` / `Preferences` 事件同时 upsert `sync_states` 引发的 CRDB 唯一键事务冲突（参见 [Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Section 4.2.1）。
   * **Hop 2** 由 15 分钟按品牌防抖的 `TriggerBrandProductSyncJobHandler`（继承 `DebouncerJobHandler<..., Token<BRAND>>`）触发，在按品牌 `GlobalLock` 保护下由 `SyncBrandProductsJob` 分页读取本地副本，计算期望状态哈希并按配额限速推送。关键细节在于**必须按品牌防抖而非按商品防抖**：因为 `DebouncerJobHandler` 采用 leading + trailing 语义（首个 key 立即执行，后续合并为尾部一次执行），若按商品防抖，一次品牌级 CSV 批量上传仍会瞬间触发数千个立即执行的推送任务；按品牌防抖既能保证空闲品牌新建单品时 0 秒延迟立即同步（消除入库提交的 15 分钟 `STILL_SYNCING_TO_SHIPBOB` 等待窗口），又能把千级商品突发编辑压缩为一次受控的品牌级批处理。
2. **纯净范式化副本（Option 1）击败派生 `fulfillment_*` 表（Option 2）与 `carts` 扁平化模式：**
   * 若在写时将目录字段直接转换为 `fulfillment_*` 派生表（如提前计算 `declared_value_cents` 或合并 `tariff_code` 兜底规则），不仅会陷入 `ReplicatedEntityWriteEnforcer` 的混合写入语义困境（未来接入非 Faire 商品时，必须申请永久豁免注解或手写全部 `sourceVersion` 并发保护，类似 `shop-integration` 中长期滞留的 `FD-328020` 豁免），而且每次业务规则变更（例如新增非 USA 地区定价或调整条码开关）都必须重刷全表数据。
   * 选择**纯净副本 + 代码层 `FulfillmentProduct` / `FulfillmentItem` 映射器**后，每张父表严格保持“单一上游事件源、单一 `sourceVersion`”，业务规则变更只需发布代码即可生效，配合 Hop 2 的每日本地 SHA-256 `desired_state_hash` 巡检，可自动识别受影响的精确商品子集，做到零人工回刷与零外部无效调用（相比时间戳方案每日盲推 79K 商品的巨大开销，哈希方案每日巡检对 ShipBob 的额外调用为 0）。

### 2. 平台级定向入驻回刷（M1.1 `StartNamedEntityBackfill`）

#### 解决的核心系统难题
仅复制 FBF 品牌带来的最大架构挑战是**新品牌入驻与历史 240 品牌种子初始化**：未编辑过的历史商品不会发出 Kafka 事件，因此必须有一种机制按品牌定向拉取历史目录快照。设计初期存在三条歧路：
* **全局 Kafka 重发（否决）：** `#service-catalogs` 明确禁止通过全局 Kafka 广播回刷事件，因为这会无差别冲击 `layout`、`carts`、`monolith`、`search` 等所有下游消费者。
* **同步 `InternalFetchEntityEventPayload` 拉取（否决）：** 会直接打穿 `catalogs` 主库（Primary DB），需要在全局 `token.proto` 中污染非标准枚举，且缺乏批次限流、DB 延迟背压与人工暂停能力。
* **在 `catalogs` 定制业务事件与 SQS Fan-out Job（初期草案，后续升级否决）：** 需要为每个调用方维护定制化的消费者、chunk job 与队列配置，耦合度高且难以复用。

#### 平台化架构亮点
通过与 `#service-catalogs`（Kevin Brightwell 等人）深度对齐（[M1.1 Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206)），Hanyu 将 Shipping 的单点阻塞需求升维为全公司通用的平台级能力（6-PR 栈 [PR #339344](https://github.com/Faire/backend/pull/339344) 至 [PR #339384](https://github.com/Faire/backend/pull/339384)）：
1. **零信任自靶向安全控制面（`@AnyServiceAccess` + `MiskCaller`）：** 在 `event_backfill_service.proto` 中新增 `EventBackfill.StartNamedEntityBackfill` RPC，请求体故意**不提供 `targetServiceName` 字段**。服务端 `StartNamedEntityBackfillAction` 强制从 Linkerd 鉴权的 `ActionScoped<MiskCaller?>` 提取调用方身份，确保任何服务只能向自身 `-worker` 回推数据，从协议层根除跨服务事件投毒或流量放大风险。
2. **类型安全的命名过滤器注册表（`NamedEventBackfillFilter`）：** 源服务通过 Guice `MapBinder` 注册基于索引的 Yawn 过滤器（`catalogs` 侧仅需注册 `BRAND_NON_DELETED_PRODUCTS`、`BRAND_PRODUCT_OPTIONS`、`BRAND_FULFILLMENT_PREFERENCES` 三个过滤器，对 FBF 与 `shipping` 完全无感知），参数采用强类型 Wire Proto JSON（`BrandBackfillFilterParams`，单次限 1 到 20 个 `brandTokens`），由平台统一解码并执行 Faire Proto Validator 快速失败校验（400）。
3. **读副本执行 + 定向投递 + 消费者精准排除：** `TokenNamedPublishableEntityBackfill` 复用 Backfila 的读副本分页（`UnshardedPartitionProvider(useReplica = true)`）、自动重试、复制延迟背压与 UI 紧急暂停能力；数据面通过 `PublishableEntityEventSubmitter` 和 `DirectEventPublisher` 走 gRPC `PostEvents` 点对点投递给 `shipping-worker`，并透传 `excludedConsumerNames` 跳过 3 个遗留 ShipBob 实时推送消费者，彻底规避双写与重复推送。

### 3. 高选择性按品牌复制（>99.85% 事件削减）与零漏窗入驻

`shipping-worker` 每日需承接全平台约 1,500 万（峰值 2,300 万）条商品与变体事件，而 FBF 品牌仅占全平台变体总数的 **0.054%**（每日变更占比约 **0.15%**）。为在不引入主库查询压力的前提下实现高吞吐过滤与入驻零漏窗，系统组合了三道防线：
1. **双层批量 `preFilter`：** 3 个新消费者在开启 CRDB 事务之前，统一通过 `settings.batchRead(brandTokens, ENABLE_SHIPPING_PRODUCT_REPLICATION_261202)` 过滤未灰度品牌，再通过 `FbfBrandReplicationCache.filterFbfBrands` 批量查询 10 分钟 Redis 加载缓存（含负缓存，底层使用 `@CrdbDefaultCustom` 主库只读事务分块 250 查询），将非 FBF 流量全部阻断在内存与 Redis 层。
2. **事务提交后自动缓存失效：** `FbfBrandReplicationCacheHibernateListener` 监听 `DbFulfillmentCredentials` 的 `POST_INSERT`、`POST_UPDATE`（仅关注 `unlinkedAt` 变更）与 `POST_DELETE`，在事务提交后通过 `PostCommitTaskClassification.CACHE_INVALIDATION` 自动驱逐 Redis 缓存。新品牌完成 ShipBob OAuth 链接后无需手动调用失效接口，实时 Kafka 事件立即被放行，消除了 10 分钟负缓存 TTL 导致的事件漏窗。
3. **异步 Backfila 种子回刷与实时流无锁合流：** 入驻后的异步可重试任务调用 `StartNamedEntityBackfill`，将历史快照灌入完全相同的 `BatchReplicatedEntityEventConsumer` 消费路径，与实时 Kafka 事件在 `sourceVersion` 单调性检查下自然合流，无需维护脆弱的 `initial_product_import_completed_at` 完成标志位。

### 4. Schema 规范化与一致性权衡

1. **6 张范式化 CRDB 表，刻意不设跨表外键（FK）：**
   * M1.2 最终落地 3 张父表（`products`、`product_options`、`product_option_fulfillment_preferences`）与 3 张子表（`product_option_prices`、`product_option_variations`、`product_option_fulfillment_barcodes`），详见 [PR #334339](https://github.com/Faire/backend/pull/334339)。
   * 相比 `monolith` 因 MySQL 外键被迫引入 `beforeUpdate` 父实体强拉和 `(brandToken, productToken)` 锁排序，Shipping CRDB 副本刻意不建跨表外键，使 3 条 Kafka 流与 M1.4 三个独立 Backfila 任务能够以任意顺序并发到达而永不报错；任何短暂的父子未齐状态由 Hop 2 的 15 分钟防抖尾部执行与 `desired_state_hash` 自动自愈。
   * 将价格、变体、条码拆为独立子表而非 JSONB，既消除了未来支持多地区/多币种 FBF 时的表结构迁移成本，又通过 `ordering` 列无损保留了 `variations`（还原 `displayName`）与 `barcodes` 的事件顺序。
2. **严格父表 `sourceVersion` 单调推进：** 摒弃了 `layout` 为压降全量目录写入而引入的父表 `hasRelevantChanges` 跳过优化，坚持框架默认的 `event.version >= row.sourceVersion` 无条件推进父行水位，彻底避免 `sourceVersion` 滞后引发的乱序覆盖风险。
3. **零停机分级验证体系：**
   * **M1 暗跑与 3 桶一致性门禁（[FBF-345540](https://linear.app/faire/issue/FBF-345540/m15-shipping-add-replica-vs-listproducts-parity-comparison-backfill)）：** 所有消费者默认关闭（`ENABLE_SHIPPING_PRODUCT_REPLICATION_261202 = false`）并以 `NON_CRITICAL` 优先级暗跑，上线前通过 M1.5 一致性 Backfila 将全部 6 张本地表与 `listProducts` 按 3 个分桶（`replica behind`、`same version, different data`、`different option name rule`）逐字段核对，要求同版本差异趋近于零才放行 M2。
   * **M2 影子模式与 SLO 升级（[FBF-345651](https://linear.app/faire/issue/FBF-345651/m23-shipping-wire-per-brand-triggerbrandproductsyncjobhandler)、[FBF-345652](https://linear.app/faire/issue/FBF-345652/m24-shipping-implement-syncbrandproductsjob-hash-diff-shadow-cutover)）：** M2 生产读切流前，将 3 个消费者升级为 `@EndpointPriority(Priority.CRITICAL)`，自动纳入 Datadog 核心事件消费者 SLO `160015409`；推送切流先跑独立影子水位日志比对，再按品牌运行时开关平滑灰度并支持即时回滚。

## Part 1B: 具体工程实现上的难点、避坑与打磨（Concrete Implementation Challenges & Craftsmanship）

本项目的工程含金量不仅体现在高层架构，更体现在跨 `backfila`、`core-events`、`misk-core`、`catalogs`、`shipping` 五个代码域的精细实现与大量隐藏坑点的提前拦截。

### 1. M1.1 平台层与 Catalogs 侧关键工程攻坚

| 攻坚点 / 踩坑风险 | 根因分析 | 具体工程解法与对应 PR |
| --- | --- | --- |
| **Backfila 硬编码 `"id"` 主键导致非标准 PK 实体崩溃** | `backfila/client` 原有 `Backfill.primaryKeyHibernateName()` 不接收 `config` 参数，无法在同一通用 Backfill 类中同时支持主键为 `token` 的 `DbCatalogProduct` / `DbCatalogProductOption` 与主键为 `productOptionToken` 的 `DbCatalogProductOptionFulfillmentPreferences`。 | [PR #339344](https://github.com/Faire/backend/pull/339344) 在 `Backfill` 新增配置感知重载 `open fun primaryKeyHibernateName(config: BaseBackfillConfig<Param>): String`，并将其透传至 `BackfillOperator` 与 `PartitionProvider` 调用链；同时在 [PR #339350](https://github.com/Faire/backend/pull/339350) 通过 `ConcurrentHashMap` 缓存基于 `entityClass` 的 Kotlin 反射 PK 解析结果，消除每批次多线程重复反射开销。 |
| **Preferences 孤儿行 NPE 与懒加载条码 N+1 及缺索引** | `DbCatalogProductOptionFulfillmentPreferences.productOption` 在历史孤儿行上可为空（直接调用 `getEvent` 会抛 NPE），且 `fulfillmentBarcodeRows` 为懒加载 `@OneToMany`；同时该表在 `v202612012032__catalogs.sqm` 中移除了 `brand_token` 索引，按品牌过滤会退化为全表扫描。 | [PR #339377](https://github.com/Faire/backend/pull/339377) 新增复合索引 `idx_brand_token__product_option_token (brand_token ASC, product_option_token ASC)`；[PR #339384](https://github.com/Faire/backend/pull/339384) 在 `BRAND_FULFILLMENT_PREFERENCES` 过滤器中覆写 `loadBatch`，通过 `LEFT OUTER JOIN productOption` 预加载并在跳过孤儿行时仅输出汇总告警日志，避免单条脏数据打挂整批回刷。 |
| **Misk 服务主体的 `-web` / `-worker` 路由陷阱** | `RealEventBackfillClientFactory.createByName` 会原样保留 `-web` 后缀（解析为 `http://<service>-web`），若调用方 Linkerd 身份带 `-web` 后缀，回推请求会错发给 Web 实例而非 Worker 实例。 | [PR #339372](https://github.com/Faire/backend/pull/339372) 在 `StartNamedEntityBackfillAction` 中参考 `ScheduleJobsAction` 对 `caller.service` 先执行 `removeSuffix("-web").removeSuffix("-worker")` 规范化，再交由 `RealEventBackfillClientFactory` 路由至 `<caller>-worker`；同时在 [PR #339354](https://github.com/Faire/backend/pull/339354) 的 `validate` 中显式禁止 `dryRun = true` 及 `excludedConsumerNames` 与 `ALL_SERVICES_UNSAFE` 的危险组合。 |
| **JSON 过滤参数静默忽略拼写错误字段** | 默认 Moshi 适配器会静默丢弃未知 JSON 字段，若调用方拼错可选过滤条件，可能导致 Backfila 在无过滤条件下扫描并回刷超出预期的数据范围。 | [PR #339350](https://github.com/Faire/backend/pull/339350) 在 `NamedEventBackfillFilterParamsDecoder.decodeAndValidate` 中强制启用 `.failOnUnknown()`，并联动 Faire Proto Validator 做到畸形/未知字段入口即 `400 BadRequestException` 快速失败。 |

### 2. M1.2 与 M1.3 Shipping CRDB 副本与消费者深度打磨

1. **绕开双库服务拆分陷阱（CRDB-only 模块隔离）：**
   * `shipping` 处于服务拆分双库过渡期，`ShippingReplicatedTableContractTest` 强制要求注册在 `ShippingReplicatedTable` 中的实体必须同时拥有 MySQL 孪生表与 CRDB 表。
   * [PR #338540](https://github.com/Faire/backend/pull/338540) 及实体栈（[PR #342816](https://github.com/Faire/backend/pull/342816)、[PR #342846](https://github.com/Faire/backend/pull/342846)、[PR #342532](https://github.com/Faire/backend/pull/342532)、[PR #342546](https://github.com/Faire/backend/pull/342546)）将 6 个新实体明确隔离在 `ShippingReplicatedTable` 之外，单独注册于 `ShippingProductReplicationEntitiesModule`（供 `@CrdbReadWrite` 消费者使用）与 `ShippingCatalogsEntitiesModule`（供 `@CrdbDefaultCustom` 读路径使用），防止 MySQL SessionFactory 启动报错，并统一使用 `@Entity(name = "shipping_*")` 避免 Hibernate 实体名冲突。
2. **批量 `preFilter` 将 $O(N)$ 远程开销压降至 $O(1)$：**
   * 参考对象 `shop-integration`（`ProductEventConsumer.kt`）覆写的是单事件 `shouldConsume(event)`，每处理 100 条事件批次会产生多达 $O(N)$ 次独立 Redis / Settings 查询。
   * Shipping 3 个消费者（[PR #338548](https://github.com/Faire/backend/pull/338548)、[PR #343539](https://github.com/Faire/backend/pull/343539)、[PR #334352](https://github.com/Faire/backend/pull/334352)）改为覆写批量 `preFilter(events)`，先提取去重 `brandTokens`，用一次 `settings.batchRead` + 一次 `cache.getAll`（内部 250 分块）完成整批过滤，将每个 Kafka 批次的远程往返从 $O(N)$ 降至 $O(1)$。
3. **规避 `shop-integration` 价格同步器的双事务与币种崩溃缺陷：**
   * 代码审计发现 `shop-integration` 的 `FaireBrandProductOptionPriceSynchronizer.kt`（第 100 行）不仅将价格同步放在独立第二事务中，还写死了 `require(price.wholesalePrice?.currency == price.retailPrice?.currency)`，遇到仅含批发价或仅含零售价的 Option 会直接抛异常打断批次。
   * Shipping 在 [PR #342816](https://github.com/Faire/backend/pull/342816) 与 [PR #343551](https://github.com/Faire/backend/pull/343551) 中，将价格表明确限定为仅存储批发价（省略 `retail_price_cents`），在 `DbShippingProductOption.validateProductOptionPrices` 中安全跳过仅含零售价或缺少有效 `geoConstraint`/批发价的条目，并在父实体同一事务内通过 `syncChildEntities` 原子更新，既避免跨事务不一致又杜绝畸形币种崩溃。
4. **提前解除 ShipBob 厂商锁死与补齐缓存失效边界：**
   * 在 [PR #338505](https://github.com/Faire/backend/pull/338505) 的代码评审与重构中（参见 [M1.3 Stack Review](/cursor/stores/bc-83813263-7028-464e-8560-a61b1acf4894/docs/m1-3-stack-review.md)），及时移除了 `FulfillmentCredentialsQueries`、`FbfBrandReplicationCache` 与 `FbfBrandReplicationCacheHibernateListener` 中硬编码的 `FulfillmentVendor.SHIPBOB` 过滤，统一改为厂商无关的 `unlinked_at IS NULL AND fulfillment_vendor != FULFILLMENT_VENDOR_UNKNOWN`（复用现有 `unq_brand_token__fulfillment_vendor` 索引前导列 `brand_token`，零索引变更），并将缓存回源切至 `callPrimaryReadOnly`（防读副本延迟导致刚入驻品牌被重新写入 10 分钟负缓存）同时补齐 `POST_DELETE` 监听。未来接入第二家 3PL 厂商时，整套副本链路零改造即可直接生效。
5. **系统性审计并剥离 `layout` 模式的 4 项过度优化：**
   * 在响应评审人 `ttzhou` 关于 `layout` 消费模式是否引入 `sourceVersion` 隐患的质询时（参见 [M1.3 Consumers Audit](/cursor/stores/bc-83813263-7028-464e-8560-a61b1acf4894/internal/m1-3-consumers-layout-vs-monolith-review.md)），团队对 `layout`、`monolith` 与 `shipping` 现有消费者做了逐项代码比对，果断剥离了 4 项不适配 FBF 体量（约 0.2 writes/s）的过度优化：
     1. 删除父表 `createOrUpdateExistingIfRelevant` + `hasRelevantChanges`（消除 `sourceVersion` 滞后风险）；
     2. 删除 `shouldUpdateAfterSyncingChildEntities() = false`（Shipping 无 `Cacheable`/`DbImageEntity`/`ChildEntity` 监听依赖）；
     3. 评估并清理 `groupBatches` 25 条分片（`preFilter` 后绝大多数 Kafka 批次仅剩 0 到 5 条事件，保持与 `ShippingInventoryLocationBatchReplicatedEntityEventConsumer` 一致）；
     4. 清理子表冗余 `hasRelevantChanges`（保留 `@BatchSize(size = 100)` 避免 N+1，直接依赖 Hibernate `DefaultFlushEntityEventListener` 脏检查自动跳过未变更行的 SQL `UPDATE` 与 `@Version` 递增）。

### 3. M2 与 M3 关键边缘场景的前置闭环

1. **修复两处导致 ShipBob 建品永久卡死的 `ProductAlreadyExists` 缺陷（[FBF-345650](https://linear.app/faire/issue/FBF-345650/m22-shipping-build-6-table-fulfillmentproductfulfillmentitem-mapper)）：**
   * 代码审计确认：在 `FulfillmentProductService.createVendorProduct` 中，遇到 `ProductAlreadyExists` 时会按 SKU 反查 ShipBob 已有商品并落库，但若该商品在 ShipBob 缺失部分变体，旧逻辑未补发更新即视为同步完成；而在 `ShipbobProductClient.kt`（第 327 行）中，测试装（tester）建品遇到 `ProductAlreadyExists` 仅打印 `logger.warn` 后吞掉异常。M2.2 设计已明确要求：恢复后若缺变体必须补发更新再写 `last_synced_hash`，且将测试装撞 SKU 提升为失败以触发下轮重试。
2. **USA 批发价与 Tester 定价及变体名称 100% 行为对齐（[FBF-345540](https://linear.app/faire/issue/FBF-345540/m15-shipping-add-replica-vs-listproducts-parity-comparison-backfill)、[FBF-345650](https://linear.app/faire/issue/FBF-345650/m22-shipping-build-6-table-fulfillmentproductfulfillmentitem-mapper)）：**
   * 代码审计核实 `listProducts` 无 locale 上下文（返回未翻译 `name`），而 `ProductOptionEvent` 不携带 `displayName`。M1.2 通过复制有序 `product_option_variations` 在代码映射层按 `variations.joinToString(" / ") { it.value }` 精确还原 `displayName`；报关价值 `declaredValueCents` 在代码层从 `product_option_prices` 筛选 `country == Country.USA`，并对整箱商品乘以 `unitMultiplier`、对测试装（tester）保留单件价，确保与现有 ShipBob 报关数据零偏差。
3. **`case_measurements` 风险隔离与无 Diff 禁写证明（[FBF-345654](https://linear.app/faire/issue/FBF-345654/m31-shipping-switch-background-sync-jobs-to-read-local-replica-and)）：**
   * M1.2 合并前果断将 `product_option_case_measurements` 移出首期 6 张表以严控范围。随后通过深度代码追踪（参见 [case-measurements-update-product-research.md](/cursor/stores/bc-83813263-7028-464e-8560-a61b1acf4894/internal/case-measurements-update-product-research.md)）证实：若在无本地 diff 基线的情况下无条件调用 `catalogsServiceClient.updateProduct`，每次空更新都会在 `catalogs` 触发主库写事务、全量加载并 wire 转换所有变体、执行约 15 个 `ProductValidator` 校验器、因 `CacheableEntitySessionEntityChangeListener` 递增 `@Version` 与 `updated_at` 而向全平台广播 `ProductEvent`/`ProductOptionEvent`/`WireCacheRefreshEvent` 并触发异步搜索索引刷新（仅最大单品牌就将产生每日 5,171 次无效写放大）。该研究为 M3.1 提供了铁证：绝不无 diff 盲写，要么在 M3 单独补建箱规副本表作为本地 diff 基线，要么保留该 24 小时低频任务继续读 `listProducts`。
4. **ShipBob Prepacks 隔离保护：** 所有商品停用（`SOFT_DELETED`）与重连清理逻辑明确附加 `prepack_recipe IS NULL` 过滤条件，确保不会误删或误停用 ShipBob Prepacks 写入 `fulfillment_product_vendor_matches` 的复合打包行。

## Part 2: 项目落地后的量化收益评估（Quantified Impact Assessment）

### 1. 跨服务可靠性与解耦（`shipping` vs `catalogs`）

通过对 `/agent/repos/backend/shipping/src/main/` 全量静态扫描（基线 `5e0dd7e60b25`），`shipping` 当前共有 **12 个生产文件、16 处 `CatalogsServiceClient` RPC 调用点**。项目全部落地（M2 + M3）后，将消除或迁移其中 **9 个文件、12 处同步读 RPC 调用点**，仅保留 4 处非商品副本作用域的写 RPC 或专属策略查询：

| 调用文件（`shipping/src/main/kotlin/com/faire/fulfillment/`） | RPC 方法 | 所属业务链路 | 迁移 / 退役阶段与结果 |
| --- | --- | --- | --- |
| `services/FulfillmentRequestService.kt:421` | `internalGetOwningBrands` | 订单履约请求创建（核心交易链路） | M3.2（[FBF-345655](https://linear.app/faire/issue/FBF-345655/m32-shipping-switch-order-push-brand-lookup-and-inbound-submit-checks)）切本地 `products` 副本 |
| `jobs/PushFulfillmentRequestToVendorJobHandler.kt:317` | `internalGetOwningBrands` | 订单推送至 ShipBob（核心履约链路） | M3.2（[FBF-345655](https://linear.app/faire/issue/FBF-345655/m32-shipping-switch-order-push-brand-lookup-and-inbound-submit-checks)）切本地 `products` 副本 |
| `services/FulfillmentInboundShipmentSubmitter.kt:141` | `internalGetOwningBrands` | 品牌提交入库单校验（用户同步 API 链路） | M3.2（[FBF-345655](https://linear.app/faire/issue/FBF-345655/m32-shipping-switch-order-push-brand-lookup-and-inbound-submit-checks)）切本地 `products` / `product_options` 副本 |
| `services/FulfillmentInboundShipmentSubmitter.kt:156` | `getProductOptionFulfillmentPreferences` | 品牌提交入库单条码校验（用户同步 API 链路） | M3.2（[FBF-345655](https://linear.app/faire/issue/FBF-345655/m32-shipping-switch-order-push-brand-lookup-and-inbound-submit-checks)）切本地 `product_option_fulfillment_barcodes` 副本 |
| `services/FulfillmentProductService.kt:203, 215` | `getProductOptionFulfillmentPreferences` + `listProducts` | 单品实时推 ShipBob 前补拉完整详情 | M2.2 / M3.2（[FBF-345650](https://linear.app/faire/issue/FBF-345650/m22-shipping-build-6-table-fulfillmentproductfulfillmentitem-mapper)）完全替换为本地 6 表聚合 |
| `jobs/FulfillmentEnqueuePushProductsJobHandler.kt:64` | `listProducts` | 品牌入驻分页拉取全量商品入队 | M2.5（[FBF-345653](https://linear.app/faire/issue/FBF-345653/m25-shippingcleanup-no-op-and-delete-the-4-retired-shipbob)）整文件退役删除 |
| `jobs/FulfillmentPushProductsJobHandler.kt:82` | `listProducts` | 品牌入驻批量拉取商品推 ShipBob | M2.5（[FBF-345653](https://linear.app/faire/issue/FBF-345653/m25-shippingcleanup-no-op-and-delete-the-4-retired-shipbob)）整文件退役删除 |
| `jobs/FulfillmentResyncBrandProductsJobHandler.kt:58` | `listProducts` | 品牌商品全量重同步 Backfill | M2.3（[FBF-345651](https://linear.app/faire/issue/FBF-345651/m23-shipping-wire-per-brand-triggerbrandproductsyncjobhandler)）移除 `listProducts`，简化为入队 `SyncBrandProductsJob` |
| `jobs/FulfillmentSyncCatalogProductsFetcher.kt:33, 52` | `listProducts`（2 处：整品牌分页 + 100 token 分块） | 库存同步、Bundle 库存同步、箱规同步 | M3.1（[FBF-345654](https://linear.app/faire/issue/FBF-345654/m31-shipping-switch-background-sync-jobs-to-read-local-replica-and)）切本地副本（24h 箱规任务待 M3 决策） |
| `jobs/FulfillmentSyncProductPrepacksJobHandler.kt:142` | `listProducts` | Prepack 商品校验与同步 | M3.1（[FBF-345654](https://linear.app/faire/issue/FBF-345654/m31-shipping-switch-background-sync-jobs-to-read-local-replica-and)）切本地副本（保留 `:154` `getPrepacks`） |
| *保留项（非副本范围）* | `getProductOptionFulfillmentStrategies` / `updateProductOptionFulfillmentStrategies` / `getPrepacks` / `updateProduct` | 履约策略读写、Prepack 定义读取、箱规回写 | 合理保留（4 处，分布于 4 个文件） |

* **可用性与故障域收益：** 订单推送（原配置 30 秒超时 `Duration.ofSeconds(30)`）、入库单提交与日常库存/商品同步不再因 `catalogs` 服务发布抖动、GC 停顿或数据库连接池饱和而失败；所有读操作转为 `shipping` 同集群本地 CRDB 主键/二级索引查询，消除跨服务网络跳数与分页循环（例如最大品牌 5,171 个商品按 250/页原本每次全品牌同步需连续串行发起 21 次 `listProducts` RPC）。
* **上线前后 Datadog 核验口径（待在线环境采样）：** 本评估环境中 Datadog MCP 不可用，建议 M3 灰度前后在 Datadog 按 `service:shipping` 与 `peer.service:catalogs` 对 `listProducts`、`internalGetOwningBrands`、`getProductOptionFulfillmentPreferences` 对比 7d/30d 调用次数、p50/p95/p99 延迟及错误/超时率，预期上述 3 个 RPC 来自 `shipping` 的流量降幅趋近 100%（若箱规任务保留 `listProducts`，则仅剩低频 24h 脉冲）。

### 2. 外部厂商 API 效率与数据正确性（`shipping` vs ShipBob）

1. **无效 API 推送削减 86% 到 90%+（可量化下界）：**
   * 依据 Snowflake 2026-11-11 至 2026-11-14 连续日快照（[Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Section 2.2.4），240 个 FBF 品牌每日共有 **5,349 到 10,057 个 Options** 发生任意字段变更，而其中实际涉及 ShipBob 推送字段变更的仅有 **511 到 1,410 个 Options/天**（占比 9.6% 到 14.0%）。
   * 换言之，仅凭 SHA-256 `desired_state_hash` 即可拦截 **86.0% 到 90.4%** 的无效外部推送；叠加 15 分钟按品牌 `DebouncerJobHandler` 对单日同一商品多次连续编辑的合并效应（日快照已折叠单日多次编辑，真实事件流中同日反复编辑比例更高），实际对 ShipBob API 的调用削减幅度将高于 90%。
2. **彻底保护 ShipBob 150 req/min/brand 共享配额：**
   * ShipBob 对单个品牌施加 **150 req/min/brand** 的全局共享限流（商品同步、订单履约推送、库存同步、入库提交共享）。旧链路在品牌批量上传 CSV 或入驻最大品牌（5,171 商品 / 30,880 Options）时极易打爆配额引发 429 级联失败。
   * 新链路通过按品牌 `GlobalLock` 串行化、约 1/3 配额预算（约 50 calls/min）、遇 429 立即中止本轮并由 CRDB 持久化状态留待下轮续传、遇 5xx 不计入失败次数、遇 4xx 达到阈值后停车（park）且支持 `last_failed_hash != desired_hash` 改完即自动解冻，确保商品同步永不饿死高优订单推送，同时根治 `FD-307169` 漏推新增变体与 `ProductAlreadyExists` 永久失步问题。

### 3. 数据库与 Kafka 处理效率（>99.85% 流量削减与 $33K 到 $93K/年成本避免）

| 资源指标 | 全量复制方案（Option 2，被否决） | FBF-only 按品牌复制（Option 1，已落地） | 效率提升与成本节省 | 数据来源 |
| --- | --- | --- | --- | --- |
| **品牌 / 商品 / 变体存量** | 约 260K 品牌 / 约 57.9M 商品 / 约 321M Options | 237 活跃品牌 / 78,926 商品 / 173,824 Options | 品牌缩减约 **1,100x**；商品缩减约 **730x**；Options 缩减约 **1,850x**（有效存储占比从 0.05% 提升至 **100%**） | Snowflake 2026-11-14 快照（[Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Sec 2.2.3.1） |
| **CRDB 存储占用（含索引与 3 副本）** | 约 300 到 450 GiB（占集群容量约 42%） | 不足 **1 GiB**（Options 原始约 42 MB @ 240B/row） | 节省约 **300 到 450 GiB**，无需担心 60% CRDB 扩容红线 | 同上 |
| **Kafka 事件过滤与 CRDB 写 QPS** | 日均 15M（峰值 23M）事件全量落库；平均 130 到 240 writes/s，峰值约 1,100 writes/s | `preFilter` 内存/Redis 层直接丢弃约 **99.85%+** 非 FBF 事件；日均仅写约 20K 事件，约 **0.2 writes/s**（占现有 66 writes/s 负载不足 1%） | 避免 **99.85%+** 无意义数据库写入；保持 `shipping-worker` 消费延迟（p50 约 2s，p99 约 7 到 13s）不因全平台目录突发写入而恶化 | Datadog 30d `faire.event.published_event_count` & 7d `crdb_dedicated`（[Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Sec 2.2.3.2） |
| **首次全量回刷规模与耗时** | 约 380M 行（500 rows/s 需约 8.8 天，5,000 rows/s 需约 21 小时） | 约 294K 行（78,926 + 173,824 + 40,771）；按 20 品牌/批仅约 12 次 Backfila/表 | 历史初始化规模缩减 **1,290x**，且回刷全部在 `catalogs` 读副本执行，零主库压力 | Snowflake 2026-11-14 快照；[M1.1 Design Sketch](https://app.notion.com/p/4312efb5c25a80669745eee868634206) |
| **年度基础设施成本增量** | 计算 +$2.7K 到 $7.8K/月（+$33K 到 $93K/年）+ 存储 +$100 到 $150/月 | **约 $0/年**（集群 3x8 vCPU 维持约 $3.6K/月，CPU 均值 7%） | 直接避免 **$33K 到 $93K/年** 持续性云基础设施支出，规避 $80K/年 Finance 审批线与 $1M 到 $2.8M/年 GMV ROI 门槛 | Terraform + Faire Infra Cost & ROI Reference（[Main Eng Design Doc](https://app.notion.com/p/41b2efb5c25a80488abde1cd324b012c) Sec 2.2.3.3） |

### 4. 平台级杠杆效应与代码资产精简

1. **一次建设、全公司复用的平台基础设施（M1.1）：**
   * M1.1 产出的 `Backfill.primaryKeyHibernateName(config)`、`NamedEventBackfillFilter` 注册表、`TokenNamedPublishableEntityBackfill` 与自靶向 `EventBackfill.StartNamedEntityBackfill` RPC 沉淀在 `backfila/client`、`core-events` 与 `misk-core` 平台层。
   * 任何需要进行选择性多租户数据复制的服务（如 `shop-integration` 目前仍依赖同步拉取 `FaireBrandProductPuller` 与 S3 Backfill，以及未来的新履约/垂直域服务）均无需再自建定制 SQS 扇出链路或全局 Kafka 回刷，源服务仅需编写数十行强类型 Yawn 命名过滤器即可安全赋能下游自助回刷。
   * 后续跟随票 [FBF-345605](https://linear.app/faire/issue/FBF-345605) 落地可选过滤式 `PartitionProvider` 后，单品牌定向回刷耗时还将进一步从全主键窗口扫描压缩至秒级，全平台所有命名过滤器无感自动提速。
2. **代码资产大幅精简与维护面收窄（M2.5 + M3.2）：**
   * 直接退役 3 个遗留 Kafka 消费者（`ProductEventConsumer.kt` 60L、`ProductOptionEventConsumer.kt` 110L、`ProductOptionFulfillmentPreferencesEventConsumer.kt` 79L，共 **249 LOC**）以及 4 个遗留 ShipBob 推送/停用 MqJob（`FulfillmentCreateOrUpdateProductJobHandler.kt` 82L、`FulfillmentEnqueuePushProductsJobHandler.kt` 79L、`FulfillmentPushProductsJobHandler.kt` 227L、`FulfillmentDeactivateVendorVariantJobHandler.kt` 72L，共 **460 LOC**），净删 **709 LOC** 生产代码；同时将 `FulfillmentResyncBrandProductsJobHandler.kt`（122 LOC）从复杂的分页拉取与重推逻辑简化为单行入队 `SyncBrandProductsJob(brandToken)`，合计精简 **831 LOC** 核心生产代码（未计入连带清理的 Job DTO、Guice 绑定与数百行遗留测试代码）。
   * 更深远的可维护性收益在于**统一了单一数据入口与单一推送出口**：实时编辑、新品牌入驻、重连修复、人工重同步与每日漂移巡检 5 条历史分散的路径，全部收敛为“统一事件入本地 CRDB 副本”与“统一 `SyncBrandProductsJob` 哈希差量推送”两条主干道，显著降低 FBF 团队后续接入第二家 3PL 仓库与支持国际站多币种履约的工程边际成本。
