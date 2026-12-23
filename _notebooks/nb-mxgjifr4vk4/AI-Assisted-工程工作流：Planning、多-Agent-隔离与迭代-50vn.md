---
id: nmy0frxaw50vn
title: AI-Assisted 工程工作流：Planning、多 Agent 隔离与迭代闭环
summary: "AI 时代工程重心已从写代码（降至约 5%）转向规划、审查与迭代；用 Coordinator + 子线程容器管理上下文，走「Design Doc → Linear → gh stack → /review-prs」闭环，同时避免被“代码库没先例”误导。"
tags: [AI Engineering, Agent Workflow, Context Management, 工程效率, Ben Cassell]
sourceTopic: mxf0cv6mk8k
sourceTitle: Ben Cassell Slack 工程交流沉淀
createdAt: "2026-12-23T17:58:26.648Z"
updatedAt: "2026-12-23T17:58:26.648Z"
---

## 核心定位

在 Agentic Coding（智能体辅助编程）时代，**工程时间的重心发生了结构性翻转**：过去是规划 10–15%、写代码 50–60%、Review 占余下；如今写代码本身只占约 5%，**高质量的 Planning（设计规划）、Review（审查把关）和基于 Bot 产出的快速迭代，几乎就是全部核心工作**。

## 结构骨架

- **多 Agent 上下文隔离架构（Coordinator + Task Sub-Agents）**：
  - 使用支持项目级编排的工具（如 Cursor Projects / Claude Code Projects）：
    - **主线程（Coordinator）**：长期持有压缩后的项目级宏观上下文（Design Doc、Slack 决策、Linear 规划）；
    - **子线程（Sub-Agents）**：每个具体实现或调研任务都在独立上下文窗口里跑，执行完只把**关键结论向上冒泡**回传主线程。
  - 这样同时避开两个极端：
    1. 每次手动开零散 Agent → 没有共享上下文，反复喂背景；
    2. 一个超长单线程从头聊到尾 → 很快打爆上下文窗口、反复压缩（Compaction）导致失忆和质量下降。
- **端到端 AI 交付流水线**：
  1. **先把 Design Doc 写透**：设计文档越清晰完整，Agent 从 0 到 1 写代码的难度就越低；
  2. **拆解追踪**：让高推理模型（如 Opus High）根据 Design Doc 自动建 Linear Project 和拆分子 Issue；
  3. **栈式生成 PR**：要求 Agent 直接按 `gh stack` 生成依赖 PR 链，并在每个 PR 标题带上 `[ISSUE-SLUG]`；
  4. **双层 Review 与迭代**：
     - 自己先过一遍，同时用 `/review-prs`（开高推理模型，显式提示关注：代码地道程度、测试范围/覆盖率/冗余度、Styleguide 合规）；
     - **不手改琐碎细节**：要么直接 prompt Bot 改，要么在 GitHub 上留一条 `comment` review，再让 Bot 照着那条 review 一次性改完。
- **查代码先例（Codebase Precedent）的使用边界**：
  - 让 Agent 去代码库搜“别人怎么写的”在代码库健康时非常高效；
  - 但它**不是否决正确方案的绝对标准**——有时候你就是第一个用新方式解决某类问题的人，不能因为 Bot 没搜到先例就放弃本来正确的架构设计。

## 关键权衡（Tradeoffs）

| 工作方式 | 优点 | 风险 / 痛点 |
| :--- | :--- | :--- |
| **单个超长对话做完整个项目** | 起手零配置 | 频繁触发上下文压缩，后期容易忘规范、写偏 |
| **Coordinator + 独立子任务线程** | 共享项目全局记忆 + 单任务上下文干净 | 需要先花时间把 Design Doc 和拆解计划立住 |
| **盲信 Bot 产出或盲信“无先例”** | 表面省事 | Bot 常生成冗余测试或过度设计，需人工把关与反问数据 |

## 避坑与边界

- **别把 AI 写出的瑕疵当个人压力**：AI 生成一些奇怪代码是常态（资深工程师的 PR 也一样），关键在于建立“先 Draft 自审 + Bot Review 挑刺 + 迭代收紧”的稳定流水线。
- **测试范围往往靠“事后剪裁”**：目前很难单靠前置 prompt 就让 Agent 一次写出完美精炼的测试，更实用的做法是生成后用 `/review-prs` 专门审测试的 **Scope / Coverage / Redundancy**。

## Ben 原话与实战出处

> “Reality in industry used to be that planning was like 10-15%, implementation was like 50-60%, and review was the rest. Implementation is now trivial, it’s like 5%... Planning and review are the whole process pretty much now, that and iterating on what the bot spits out.” — `dm-D0C8EUEQSH5.md` (2026-11-18)

> “Basically you get a main ‘coordinator’ thread that you chat with, and it delegates work to sub-agents in threads... only the important stuff bubbles up and gets shared with new agents. (Contrasted with 1. zero shared context, or 2. one really long running single agent which quickly exhausts its context window and starts compacting.)” — `dm-D0C8EUEQSH5.md` (2026-11-26)

> “Having the bot take a look around at what other code already does is always a good approach IF the code base is in a good state. But it’s not an exclusive means of ruling out whether or not you should do something. Sometimes you’ll be the first person to do something new in some new way.” — `dm-D0C8EUEQSH5.md` (2026-12-07)

## 10 秒自测

1. 为什么在 AI 时代，使用 Coordinator + 独立子线程比“一个超长对话做完整项目”效果好得多？
2. 什么时候应该参考 Agent 搜出来的代码库先例，什么时候不应该被“没搜到先例”拦住？
