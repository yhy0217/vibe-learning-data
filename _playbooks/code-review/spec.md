---
name: code-review
description: Code Review 自检与评审规范（/review）：对照设计文档意图、核对现有 codebase pattern、识别 over-engineering/冗余/风格缺陷与检验测试有效性。
globs:
alwaysApply: false
---

# Code Review 规范（/review）

在提交自己的 PR 前或 Review 他人 PR 时，按下面顺序逐项核对：

## 1. 意图对齐（Feature Intention）
- 对照给定的 Design Doc / PRD / Issue，确认实现是否准确落了核心意图与边界条件，有没有偏离设计方向或悄悄引入未讨论的副作用。

## 2. 对照现有 Codebase Pattern（No Accidental Reinvention）
- 对比仓库中已有的类似功能/参考文件：是否在目录位置、命名、抽象层级、错误码、日志与调用方式上保持一致？
- 是否存在重复造轮子？如果偏离了现有 pattern，是否有足够强硬的理由并在 PR 描述里说明？

## 3. 复杂度、缺陷与冗余检查（Correctness & Simplicity）
- **Over-Engineering 检查**：有没有为了假设的未来需求引入多余接口、配置项或抽象层？能否删掉一半代码依然清晰工作？
- **正确性与边界**：并发竞争、幂等重试、超时传播、空集/大批量输入、资源泄漏与权限边界是否安全？
- **风格与冗余**：有没有死代码、重复逻辑、过度注释或跟本次 PR 无关的顺手改动？

## 4. 测试审查（Test Design）
- 这些测试是否真的必要且验证了核心行为与失败路径？是否存在漏掉关键边界、或者把内部实现细节锁死的低价值测试？
