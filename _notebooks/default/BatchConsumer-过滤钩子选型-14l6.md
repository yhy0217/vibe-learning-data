---
id: nmxglvh5414l6
title: BatchConsumer 过滤钩子选型
summary: 纯内存字段过滤用 shouldConsume；需查缓存/库或开关短路时用 preFilter，防 N+1 且保留父类默认过滤。
tags: [BatchReplicatedEntityEventCons, preFilter, shouldConsume, 批量I/O]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxglqacglqhy
sourceSelection: "shouldConsume(event)（逐条回调）：框架会对批里的每条事件逐个调它。绝大多数消费者只需要看事件自己身上的字段就能拍板（比如 event.retailerToken != null、event.handlerType == ADS_CAMPAIGN，以及父类默认自带的 !event.hasPendingTranslations() 过滤未翻译完的半成品），纯内存判断零开销，所以大家几乎都写在这里。\npreFilter(events: List)（整批前置过滤）：它是专门留给「必须查外部存储（Redis / 数据库）才能决定留谁」的口子，执行在 shouldConsume 和写库"
createdAt: "2026-12-09T20:53:46.504Z"
updatedAt: "2026-12-09T20:53:46.504Z"
---

## 场景与约束
在基于 `BatchReplicatedEntityEventConsumer` 实现「按 FBF 品牌过滤」的复制消费者时，需要结合总开关判断是否启用，并查询 `FbfBrandReplicationCache`（Redis，未命中回源从库）决定整批事件里哪些需要消费。单批通常包含多条事件（如 100 条），需避免逐条触发外部 I/O，同时不能破坏父类原有的半成品事件过滤。

## 方案对比（A vs B）
- **方案 A：覆写 `preFilter(events: List)`（推荐）**
  - 执行时机在 `shouldConsume` 和写库事务之前，面向整批事件。
  - 优势：可先对整批事件的 `brandToken` 去重，仅发 1 次批量 Redis 查询（未命中也只查 1 次从库），彻底避免 N+1 I/O；总开关关闭时直接返回空列表，零缓存/数据库开销；筛完后框架仍会自动对保留事件执行父类默认的 `shouldConsume`（如 `!event.hasPendingTranslations()`），安全网不丢失。
- **方案 B：覆写 `shouldConsume(event)`（不适用本场景）**
  - 逐条回调，面向单条事件的纯内存字段判断（如 `event.retailerToken != null`、`event.handlerType == ADS_CAMPAIGN`）。
  - 劣势：若在里面查缓存或数据库，100 条事件会退化成 100 次 I/O（N+1 问题），且容易不小心覆盖掉父类默认过滤逻辑。

## 适用与不适用条件（When to use / When NOT to use）
- **When to use `preFilter`**：过滤逻辑依赖外部存储（Redis / DB / RPC）、需要整批去重合并查询，或需要在进入事务前按总开关整批短路。
- **When NOT to use `preFilter`**：只看事件对象自身内存字段就能决定是否消费时，直接覆写 `shouldConsume` 更简单直观。

## 标杆代码路径 / 避坑点
- **核心类与组件**：`BatchReplicatedEntityEventConsumer`、`FbfBrandReplicationCache`。
- **避坑点**：不要因为全仓库绝大多数消费者覆写了 `shouldConsume`、只有极少数用了 `preFilter`，就误以为 `preFilter` 是冷门或不推荐的写法——频次低只是因为大多数消费者不需要查外部存储。
