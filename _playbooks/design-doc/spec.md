---
name: design-doc
description: Design Doc 写作规范：清晰的问题定义与 Non-Goals、服务边界与数据归属、候选方案权衡（Why-Not）、失败模式/迁移回滚与工程量估算。
globs:
alwaysApply: false
---

# Design Doc 写作规范

## 1. 背景、目标与非目标（Context, Goals & Non-Goals）
- 用 3 句话讲清「解决什么真实业务/系统瓶颈」「成功的量化指标是什么」。
- 必须显式写出 **Non-Goals（本次不做什么）**，防止评审发散和范围蔓延。

## 2. 现状与可参照实现（Current State & Precedents）
- 列出当前相关服务边界、关键文件/表路径以及仓库里可参照的类似实现，说明本次复用哪些、不复用哪些。

## 3. 核心设计（Architecture, Ownership & Contract）
- 用一张清晰的系统图交代服务边界、Sync RPC vs Async Event 路径和数据流。
- 明确 **Data Ownership（谁是 Source of Truth）**、Schema/索引设计的访问模式依据、接口契约与幂等键设计。

## 4. 候选方案对比（Alternatives Considered & Why-Not）
- 至少写一个**更轻量的替代方案**，用紧凑表格对比：改动范围、一致性/性能、引擎代价、长期维护成本，并明确写出「为什么不选它」。

## 5. 失败模式、迁移、可观测性与工期（Day-2 & Effort）
- 交代依赖超时/重复消息/部分失败时的降级与恢复策略、零停机迁移/Backfill/回滚方案、关键 Metrics 与告警。
- 按里程碑拆分 **Estimated Engineering Work**（含未知风险点与依赖项）。
