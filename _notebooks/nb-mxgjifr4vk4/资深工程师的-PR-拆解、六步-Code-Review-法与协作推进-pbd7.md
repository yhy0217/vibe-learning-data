---
id: nmy0frxazpbd7
title: 资深工程师的 PR 拆解、六步 Code Review 法与协作推进
summary: 用六步法高信噪比审 PR（先起只读 AI Review + 善用 GitHub Viewed 折叠自动生成与测试文件 + 专注核心逻辑）；大 PR 用 gh stack 拆链并流水线并行自审，同时把纯重构与行为变更分开。
tags: [Code Review, PR Stacking, gh stack, 工程协作, Ben Cassell]
sourceTopic: mxf0cv6mk8k
sourceTitle: Ben Cassell Slack 工程交流沉淀
createdAt: "2026-12-23T17:58:26.651Z"
updatedAt: "2026-12-23T17:58:26.651Z"
---

## 核心定位

在团队协作中，**PR 的组织方式决定了审查速度和代码质量**。好的作者把大改动拆成小而清晰的栈式 PR、让 Reviewer 五分钟看懂；好的 Reviewer 有一套固定节奏，先剥离噪音再盯死核心逻辑，不被庞大的 Diff 淹没。

## 结构骨架

- **Ben 的六步 PR Review 实战法**：
  1. **立刻启动只读 AI Review**：在本地跑 `/review-prs`，要求只把意见发在聊天里、**绝不自动发到 GitHub**，先让 Bot 在后台跑着；
  2. **重度使用 GitHub 的 “Viewed” 勾选框**：看完一个文件就折叠；后续作者如果改了这个文件，GitHub 会自动重新展开，绝不漏看也不会重复读；
  3. **先批量勾掉噪音与测试**：自动生成文件（autogen）先标记 Viewed 跳过；测试文件也先折起来留到最后看；
  4. **逐个精读剩下的核心逻辑文件**：专注逻辑漏洞、代码整洁度与边界遗漏，在同一个 Review Thread 里边看边攒评论；
  5. **回看测试文件**：确认测试覆盖面合理、没有明显无效测试或缺失分支；
  6. **交叉核对 Bot 意见**：把 AI 审出的问题逐条过筛——丢掉无关噪音，对可疑结论要求它拿代码证据支撑，只把真正有价值的补充进自己的 Review。
- **PR 拆分与栈式交付（PR Stacking）**：
  - **工具与原理**：用 `gh stack`（替代旧的 Graphite，更快且直接在 GitHub PR 顶部 `2/6` 查看整条栈，无需额外 UI）把 1300 行大 PR 拆成 `main ← PR1 ← PR2 ← PR3`；合并 PR1 后自动把 PR2 rebase 到 `main`。
  - **流水线并行自审**：Reviewer 在看 PR 1 时，自己并行自审并打磨 PR 2；PR 1 一合，PR 2 立刻处于高质量待审状态，人机都不空等。
  - **纯重构与行为变更拆分**：先提一个 **Functional No-Op（纯搬运/抽共享漏斗，不改任何行为）** 的前置 PR，再在后续 PR 里改行为，大幅降低 Reviewer 认知负担。
  - **PR 体积心理学与测试拆分**：虽然逻辑代码的权重高于测试和构建文件（Bazel），但 Reviewer 天生对单个巨型 PR 过敏——当实体/测试文件过大时，直接**按测试文件拆成多个独立 PR**，审批速度会快得多。
- **PR 标题、描述与催审礼仪**：
  - **标题带工单号**：如 `[FBF-345537] ...`，一眼关联 Linear，且在 Trunk / `git log` 里极易检索。
  - **PR Description 权衡**：精炼之余保留新增表名/字段名及高层 What/Where/Why，这样日常用 `git log | grep foo` 就能搜到，不必开极慢的 `git log -p | grep foo`。
  - **催审节奏**：区分必选 Reviewer 与旁观/Shadow Reviewer（不阻塞合并）；改完 Comment Review 后主动点 Reviewer 旁的刷新图标重新触发通知；小 PR 约 2 小时无回应可礼貌 `/poke`，`/nag-reviewers` 只留给线上 SEV 紧急修复。

## 关键权衡（Tradeoffs）

| 做法 | 优点 | 缺点 / 注意点 |
| :--- | :--- | :--- |
| **一个 1300 行完整 PR** | 不用管理分支依赖 | Reviewer 心理抗拒、延迟极高、意见混杂难收敛 |
| **`gh stack` 拆成 5–6 个小 PR** | 审查快、可流水线并行自审、单点回滚简单 | 需要维护栈依赖与 rebase（交给 `gh stack` 自动化） |
| **PR 描述极简 vs 带关键表/类名** | 极简省写字；带关键词便于 `git log \| grep` | 避免贴大段废话，只保留“高检索价值”的符号名与意图 |

## 避坑与边界

- **别直接把 AI Review 原封不动贴到别人 PR 上**：AI 经常夹杂误报，先在本地只读跑完、人工核实证据后再发，才是对同事时间的尊重。
- **Shadow Review 是极佳的学习渠道**：把资深同事的 PR 当作活教材，就算只看别人的评论或留一句提问，也能快速建立“哪里一眼扫过、哪里必须细抠”的直觉。

## Ben 原话与实战出处

> “1. Immediately start a readonly review using `/review-prs` in chat (not posting anything)... 2. Make heavy use of GitHub’s ‘Viewed’ button... 3. Close autogen files and leave tests for the end. 4. Inspect logic files one-by-one. 5. Check tests. 6. Review bot output, drop irrelevant ones, keep good catches.” — `dm-D0C8EUEQSH5.md` (2026-11-23)

> “While the other reviewers are doing PR 1, I’ll be self-reviewing PR 2 in the stack. Then when I merge PR 1, PR 2 is in better shape...” — `dm-D0C8EUEQSH5.md` (2026-12-03)

> “Reviewers are allergic to big individual PRs for some reason. But if you take the exact same thing and chop it up and give it to them in 10 PRs they’re like ‘Oh cool so much better’.” — `dm-D0C8EUEQSH5.md` (2026-12-11)

## 10 秒自测

1. Ben 的六步 Code Review 法里，为什么要把自动生成文件和测试文件先折起来，最后再看测试和 AI Review 意见？
2. 为什么在 PR Description 里保留新增表名/核心类名，能显著提升日后的 `git log` 检索效率？
