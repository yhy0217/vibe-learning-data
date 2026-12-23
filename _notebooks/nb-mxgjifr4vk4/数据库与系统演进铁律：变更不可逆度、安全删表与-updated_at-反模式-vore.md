---
id: nmy0frxatvore
title: 数据库与系统演进铁律：变更不可逆度、安全删表与 updated_at 反模式
summary: "架构变更按不可逆度排序（DB > Proto/Topic/API > Settings > 代码）；删表/删列必须等代码下线充分烘焙后再删；绝不用 ORM 自动维护的 updated_at 承载业务逻辑或脏检查。"
tags: [Database Migration, Schema Design, updated_at, 微服务边界, Ben Cassell]
sourceTopic: mxf0cv6mk8k
sourceTitle: Ben Cassell Slack 工程交流沉淀
createdAt: "2026-12-23T17:58:26.645Z"
updatedAt: "2026-12-23T17:58:26.645Z"
---

## 核心定位

在分布式微服务里，**决定一项改动有多难推、要花多少精力对齐的，不是代码行数，而是“改错了有多难撤回（Permanence）”**。数据库 Schema 和跨服务契约一旦落地几乎不可逆，因此在设计期就要守住安全删表、避免重载系统时间戳、尊重服务边界三条铁律。

## 结构骨架

- **变更摩擦成本 / 不可逆度阶梯（由高到低）**：
  1. **Database Schema（数据库表/列/索引）**：最永久、最难撤回，也是最值得提前争辩清楚的部分；
  2. **Protos / Event Topics / Public API Surfaces**：跨服务契约，改了会影响所有上下游；
  3. **Feature Settings（开关配置）**：影响线上行为但可秒级回切；
  4. **纯内部业务代码**：最容易迭代和重构。
- **数据库迁移与安全删列/删表规程**：
  - **新增迁移顺序**：先拿到 Review 批准 → 用工具跑完线上迁移 → 再合并依赖新表的代码（**Run migrations first, then merge**）。
  - **安全删列 / 删表（Two-Phase Drop）**：必须先发版把代码里对该列/表的全部引用删干净，并让生产稳定运行足够长时间（bake）之后，才发第二个 PR 删库里的列/表——确保万一线上出 Bug 回滚代码，回滚到的旧版本也不会去读写已经不存在的列。
- **`updated_at` 反模式与三种脏检测替代方案**：
  - **为什么绝不能用 `DbTimestampedEntity.updated_at` 做业务逻辑**：
    1. **无限循环陷阱**：同步任务写回 `last_synced_at` 时，ORM 事务会顺手把 `updated_at` 也更新到最新，导致 `updated_at >= last_synced_at` 永远成立，同步任务死循环反复触发；
    2. **隐式污染**：任何无关的 Backfill 或框架字段改动都会拨动 `updated_at`，它应被视作像自增 `id` 一样的数据库实现细节，而非业务语义字段；
    3. 同理，表示“被排除不再重试”应显式建 `excluded_at` + `push_exclusion_reason`，不要把隐藏含义塞进 `updated_at`。
  - **Ben 给出的 3 种干净替代方案**：
    1. **独立同步状态表（Separate Join Table）**：把同步水位/状态彻底挪离主实体表；
    2. **领域哈希比对（Domain Hash）**：比对 `desired_hash != last_synced_hash`，同时留一个 `FORCE_*_RESYNC` 开关作为强刷逃生舱；
    3. **事务触发 + 防抖队列（Transactional Job + `DebouncerJobHandler`）**：利用 SQS 最长 15 分钟延迟天然合并窗口内的突发修改，彻底消灭周期性“脏行扫表”任务。
- **1:1 拆表 vs 原表加可空列的判断准则**：
  - 只有 1～2 个字段（如 `reason` + `excluded_at`）且与主表严格 1:1 时，直接加在主表更干净；只有未来预期会持续膨胀出复杂重试状态（退避次数、错误明细等）时才拆独立状态表。
- **微服务化后的服务边界与所有权**：
  - 单体时代代码放错位置代价很低；拆出微服务后，核心服务（如 `shipping`）很容易沦为各团队做完即丢的“垃圾场（dumping ground）”，因此服务 Owner 对新表/新逻辑落位有强烈把关是合理且健康的。

## 关键权衡（Tradeoffs）

| 脏检测 / 触发方式 | 优点 | 缺点与前提 |
| :--- | :--- | :--- |
| **用 `updated_at > last_synced_at` 扫表** | 看似少写字段 | 极易死循环、被 Backfill 误触发，属明确反模式 |
| **领域哈希（`desired_hash`）** | 精确拦截无关字段编辑、自动捕捉代码/配置变更 | 需配合强制重推开关（`FORCE_*_RESYNC`）应对极端手工修复 |
| **事件触发 + 15m `DebouncerJobHandler`** | 消灭轮询扫表与时间戳比较、15m 窗口天然批合并 | 需确认 Debouncer 的 leading/trailing 语义，防按单品防抖打爆限流 |

## 避坑与边界

- **给数据库删列前别图省事合在一个 PR**：同一 PR 里既删代码引用又删列，只要发布窗口有旧实例在跑或需要回滚，线上立刻报错。
- **给只写 1～2 个列的 1:1 附属信息别盲目建新表**：多一张表就多一次 JOIN 与维护面，先评估未来列数是否真的会增长。

## Ben 原话与实战出处

> “DB changes are always the things you have to fight hardest for. Because of how permanent they are. Next is probably protos [and event topics and API surfaces] and then settings and then everything else lol.” — `dm-D0C8EUEQSH5.md` (2026-12-08)

> “Dropping tables and columns — that’s always something dangerous to do and so typically you wait until well after the column is gone from the code base before you delete anything from the DB... if production needed to roll back, you’d want them to roll back to a time when the tables or columns still aren’t being used.” — `dm-D0C8EUEQSH5.md` (2026-12-02)

> “I’d rather not lean on `updated_at` to carry hidden meaning... if you have a transaction to update `last_synced_at`, it will always also update `updated_at`, which means that `updated_at` is always >= `last_synced_at` and your dirty handling job will fire non-stop forever.” — `channels/eng-shipbob-integration-C09MLEHLERH-1794848538.811519.md` (2026-11-16) & `1795099202.745339.md` (2026-11-26)

## 10 秒自测

1. 为什么在数据库里删一列必须分成“先删代码引用并烘焙 → 再删数据库列”两个发布阶段？
2. 为什么说把 `updated_at` 当作同步脏检查依据会造成死循环，Ben 给出的三种替代解法分别是什么？
