---
name: coding-standards
description: Coding 与测试规范：先查现有 codebase pattern 对齐风格与命名、克制抽象避免 over-engineering、设计高信噪比单元测试与集成测试。
globs:
alwaysApply: true
---

# Coding 规范

## 1. 写前先看邻近与同类文件（Follow Local Patterns）
- 动手写代码前，先读取同模块及仓库中 1~2 个同类功能的真实文件，严格对齐目录分层、命名规范、日志格式、错误处理与依赖注入习惯。
- 不为一次性需求造通用框架或过度抽象（Anti-Over-Engineering）；优先复用仓库已有 helper / client / middleware。

## 2. 清晰与可维护性
- 保持函数职责单一、控制早返回（Early Return）减少深层嵌套；对外契约和边界条件（空值、超时、幂等、并发）显式处理，不静默吞错。
- 注释解释「为什么这样权衡（Why）」，不重复代码字面意思（What）。

## 3. 测试设计规范（Test Strategy）
- 优先覆盖**核心业务不变量、边界条件、错误/重试路径与权限隔离**，而不是为了凑行覆盖率写脆弱的 mock-everything 测试。
- 写每个测试前先问：如果未来把实现改成错的，这个测试能抓到吗？如果只是重构内部细节，这个测试会不会误报？
