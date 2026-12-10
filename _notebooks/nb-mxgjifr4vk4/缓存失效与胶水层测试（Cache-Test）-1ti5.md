---
id: nmxhsbnzu1ti5
title: 缓存失效与胶水层测试（Cache Test）
summary: 测试缓存与数据库胶水层时，避免 mock 事务层写假单测，应用真实集成测试跑通正负缓存与失效闭环。
tags: [Testing, Cache Invalidation, System Practice]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxhq7t7s8msk
sourceThread: mxhpjl55fwcz
sourceSelection: 重点跑通三条真实场景：① 活跃/过期/未绑定/已解绑的批量过滤；② 先查返回空（预热 false）→ 事务写入新 ShipBob 凭证 → 再查立刻包含该品牌；③ 先查包含该品牌（预热 true）→ unlink 解绑 → 再查立刻排除。
createdAt: "2026-12-10T16:42:05.754Z"
updatedAt: "2026-12-10T16:42:05.754Z"
---

## 核心定位

解决「缓存 + DB + ORM 事务」这类 **Glue Code（胶水代码）** 测试失真的痛点。这类组件本身几乎没有复杂纯算法，核心价值全在组件间的协作，因此测试本质是验证**真实读写与缓存一致性闭环**，而不是验证 mock 返回值。

## 结构骨架

- **测试选型判断（写测试前先自问）**
  - **纯内存计算 / 复杂规则** -> 写毫秒级 **Unit Test（单元测试）**，隔离外部依赖。
  - **DB / Cache / 事务 / ORM 协作** -> 写 **Component / Integration Test（组件/集成测试）**，走真实 `Transactor`（事务管理器）、数据库与缓存层。
- **Cache-DB 集成测试必跑三条真实链路**
  1. **混合态批量过滤（Batch Filtering）**：同一次批量查询混入「有效 / 过期 / 未绑定 / 已解绑」等多种状态，验证查询条件与缓存批量读写不漏不串。
  2. **负缓存写入翻转（Negative Cache -> Write -> Hit）**：先查返回空或 `false`（预热负缓存） -> 事务写入新记录 -> 触发 `invalidate`（手动或 ORM Listener 自动失效） -> 再查**立刻**读到新数据。
  3. **正缓存解绑/删除翻转（Positive Cache -> Delete -> Miss）**：先查命中（预热 `true` 正缓存） -> 事务删除或解绑 -> 触发失效 -> 再查**立刻**排除，防止脏读。

## 关键权衡（Tradeoffs）

| 维度 | Mock-heavy Unit Test（重 Mock 单元测试） | Component / Integration Test（组件/集成测试） |
| :--- | :--- | :--- |
| **执行速度** | 毫秒级，无外部依赖 | 秒级，依赖真实 DB / 缓存环境 |
| **真实 Bug 拦截力** | 极低（绕过 SQL、事务时机与 Listener） | 高（直接覆盖胶水代码、并发与缓存一致性） |
| **维护成本** | 偏高（强绑定内部调用，改实现就碎） | 更低（删掉冗余 mock，测黑盒行为更短更稳） |

## 避坑与边界

- **切忌 Mock 掉 `Transactor` 或 ORM 层**：一旦把事务回调 mock 掉，测试就退化成「验证我自己写的 mock 返回了我自己塞进去的值」，防不住 SQL 写错、Listener 漏挂或事务未提交就失效等真实线上 Bug，Code Review 极易被打回。
- **别漏测 Negative Caching（负缓存）失效**：防穿透常会把「查不到」也缓存为 `false`；若只测命中路径，漏测「先查空 -> 新写入 -> 再查」，线上就会出现新配置生效延迟整整一个 TTL 的事故。
- **先找仓库里的标杆先例**：动笔前先搜代码库中同类缓存或 Listener 的测试位置与写法，直接对齐团队的集成测试范式，避免粒度过细或造假测试。

## 10 秒自测

1. 为什么测试「DB 批量查询 + 缓存」这类胶水组件时，mock 掉 `Transactor` 的单元测试防护价值很低？
2. 验证一个带负缓存与失效机制的读缓存时，最核心的两条状态翻转场景是什么？

<details><summary>点击核对要点</summary>

1. 这类组件的核心逻辑都在「SQL 查询 + 事务边界 + 缓存读写与失效」的协作上；mock 掉 `Transactor` 等于把真正的胶水代码全绕过去了，只测了 mock 配置本身。
2. ① **负转正**：先查空（预热 `false`） -> 事务写入 -> 失效 -> 再查立刻命中；② **正转负**：先查命中（预热 `true`） -> 事务删除/解绑 -> 失效 -> 再查立刻排除。

</details>
