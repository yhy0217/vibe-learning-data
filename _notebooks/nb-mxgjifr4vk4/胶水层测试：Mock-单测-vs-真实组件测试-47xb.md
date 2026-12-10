---
id: nmxhq9jkn47xb
title: 胶水层测试：Mock 单测 vs 真实组件测试
summary: 如何为 DB、事务与缓存等胶水层组件选对测试粒度，避免过度 Mock 导致只测了假数据而漏掉真实链路 Bug。
tags: [Testing, Component Test, Mocking, Cache]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxhq7t7s8msk
sourceThread: mxhpjl55fwcz
createdAt: "2026-12-10T15:44:27.479Z"
updatedAt: "2026-12-10T15:44:27.479Z"
---

## 核心定位

后端工程里有大量**胶水层组件（Glue Code）**：本身几乎没有复杂算法，核心价值是把 **DB、事务管理器（`Transactor` / ORM）、缓存（如 Redis）和事件监听器**正确粘在一起。给这类组件写重度 `Mock` 的 **Unit Test（单元测试）**，本质上只是在验证“我自己写的 Mock 返回了我自己塞进去的值”，防不住真实 Bug，也极易在 Code Review 中被打回。

## 结构骨架

- **Stage 1：写测试前先判别组件本质**
  - **纯内存计算 / 复杂规则 / 算法分支** -> 写毫秒级 **Unit Test（单元测试）**，快速穷举边界输入。
  - **DB 查询 / 事务边界 / 缓存读写 / ORM 回调** -> 直接写 **Component / Integration Test（组件/集成测试）**，走真实依赖，不 `Mock` `Transactor` 或 ORM 层。
- **Stage 2：对齐仓库标杆（Codebase Precedent）**
  - 动笔前先搜代码库里同类功能的现有实现（“业务双胞胎”），对齐它的测试层级、目录位置和核心用例覆盖面，避免粒度过虚或重复造轮子。
- **Stage 3：测透真实状态流转链路（以 Cache + DB 为例）**
  - **混合状态批量过滤**：同时构造活跃、过期、未绑定、已解绑等记录，验证真实 SQL 过滤逻辑。
  - **负缓存失效链路（Negative Cache -> Write -> Invalidate）**：先查返回空（预热负缓存 `false`）-> 真实事务写库 -> 触发失效（自动 Listener 或手动 `invalidate`）-> 再查立刻命中新数据 `true`。
  - **正缓存失效链路（Positive Cache -> Unlink/Delete -> Invalidate）**：先查命中（预热 `true`）-> 真实事务解绑或删除 -> 触发失效 -> 再查立刻排除。

## 关键权衡（Tradeoffs）

| 维度 | 重度 Mock 的 Unit Test | 走真实依赖的 Component Test |
| --- | --- | --- |
| **最适合测什么** | 纯内存计算、复杂分支逻辑 | DB + 事务 + 缓存 + 框架回调的协作 |
| **执行速度** | 毫秒级，极快 | 较慢（需启动轻量 DB / 缓存环境） |
| **防 Bug 真实度** | 低（绕过了 SQL、事务闭包与失效时机） | 高（直接验证端到端读写与状态切换） |
| **代码简洁度** | 往往要写大量假桩（Stub/Mock），又长又脆 | 省掉假 Mock，往往更短、更贴近真实用法 |

## 避坑与边界

- **不要 Mock `Transactor` / ORM 事务闭包**：一旦把事务执行器 Mock 掉，传入的 DB 查询 lambda 根本不会真正执行，胶水层最容易出错的“粘合处”被完全跳过。
- **别只测单次读写，漏测“跨状态失效”**：缓存组件最隐蔽的线上事故不是第一次查错，而是**负缓存不失效**（新数据入库后仍长期返回 `false`）或**解绑后脏读**（数据失效后仍返回 `true`）。
- **即使暂未接入自动失效（如 ORM Listener），也别退回假单测**：就算当前只暴露手动 `invalidate` 方法，也应跑真实 `Transactor` 并补齐「预热缓存 -> 真实写库 -> 手动 `invalidate` -> 立刻读到新值」的用例。

## 10 秒自测

1. **动手写测试前，怎么用一句话快速决定该写 Unit Test 还是 Component Test？**
   <details><summary>点击核对要点</summary>问自己：这个类的核心价值是「纯内存计算」，还是「和 DB / 缓存 / 框架的协作」？前者写 Unit Test；后者直接参考仓库同类先例写 Component / Integration Test，尽量不 Mock 事务和 ORM 层。</details>
2. **测试带负缓存（Negative Caching）的查询组件时，哪两条真实链路最不能漏？**
   <details><summary>点击核对要点</summary>① 先查为空预热 `false` -> 事务写库 -> 失效后立刻读到 `true`；② 先查命中预热 `true` -> 事务删除/解绑 -> 失效后立刻排除。</details>
