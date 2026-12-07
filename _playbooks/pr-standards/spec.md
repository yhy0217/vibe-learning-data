---
name: pr-standards
description: PR 拆分与提交规范：控制合理 PR 体积与单一职责拆分、精炼高信息量 PR Description 模板与提交前自检。
globs:
alwaysApply: false
---

# PR 提交规范

## 1. PR 大小与拆分原则（PR Sizing & Slicing）
- **理想变更规模**：单个 PR 聚焦 1 个清晰意图，核心手写代码变更尽量控制在 **150～400 行以内**（不含自动生成代码、lockfile 与测试夹具）。
- 超过 ~500 行时，主动按可独立合入的纵向/横向层拆分（例如：① Schema/契约与只读准备 → ② 核心逻辑实现（Feature Flag 保护）→ ③ 接入入口与清理），绝不把「重构 + 新功能 + 格式化」混在同一个 PR 里。

## 2. 精炼高信息量 PR Description 模板
- **What & Why**（2~3 句）：解决什么问题、对应哪个 Design Doc / Issue / Slack 上下文。
- **Key Decisions & Precedent**（要点列表）：关键设计选择、参考了仓库哪个现有实现、为什么没选另一个方案。
- **Risk & Rollout**：是否涉及 DB 迁移、向后兼容、Feature Flag 或回滚步骤。
- **Verification**：实际跑了哪些单测/集成测试/手工验证（贴关键结果而非泛泛写「tested」）。

## 3. 提 PR 前 2 分钟自检
- 先自己从头到尾读一遍 `git diff`，删掉调试日志、无关改动与未使用的代码，确认每个文件变更都服务于本次 PR 目标。
