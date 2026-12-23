# Ben Cassell Slack Export Index

- **Exported**: 2026-12-23
- **Participants**: Ben Cassell (`U0BJPNWKRDY`) & Hanyu Yao (`U0BSLKBG91A`)
- **Date Range**: 2026-10-13 ~ 2026-12-17

## Raw Archive Files

| File | Scope | Volume | Technical Signal |
| --- | --- | --- | --- |
| `dm-D0C8EUEQSH5.md` | 1:1 DM (`D0C8EUEQSH5`), chronological, with all 4 nested threads expanded | 381 top-level messages + 13 thread replies (113 KB) | **High** — DI/Guice & 60s timeout binding, DB permanence hierarchy & safe column/table drops, `updated_at` anti-pattern & `DebouncerJobHandler`, 6-step PR review pass, `gh stack` vs Graphite, AI Projects coordinator/sub-agent workflow, Design Doc alignment & opinionated defaults, PR sizing/splitting & `/poke`, microservice boundaries |
| `channels/eng-shipbob-integration-C09MLEHLERH-1795099202.745339.md` | `#eng-shipbob-integration` Design Doc v2 alignment thread | Root + 25 replies (17.8 KB) | **High** — Desired-state hash + `FORCE_*_RESYNC` escape hatch, `updated_at` infinite-loop analysis & 3 solutions (join table / domain hash / `DebouncerJobHandler`), formal sign-off |
| `channels/eng-shipbob-integration-C09MLEHLERH-1796659297.575519.md` | `#eng-shipbob-integration` M1.2 CRDB migrations PR `#334339` thread | Root + 16 replies (11.5 KB) | **High** — Run migrations before merging PR, `case_measurements` diff vs no-op `updateProduct` cost analysis |
| `channels/eng-shipbob-integration-C09MLEHLERH-1796239053.192339.md` | `#eng-shipbob-integration` ShipBob retry flow rollout thread | Root + 17 replies (8.6 KB) | **High** — Staged canary rollout playbook (data-driven brand selection, webhook lag awareness, 12 Datadog monitors before rollout, OnDuty heads-up, holiday baking window) |
| `channels/eng-shipbob-integration-C09MLEHLERH-1794848538.811519.md` | `#eng-shipbob-integration` ShipBob retry flow schema thread | Root + 15 replies (5.6 KB) | **High** — 1:1 join table vs nullable columns tradeoff, explicit `excluded_at` over hidden meaning in `updated_at` |
| `channels/eng-shipbob-integration-C09MLEHLERH-1796313755.126069.md` | `#eng-shipbob-integration` M1.2 heads-up thread | Root + 2 replies (1.6 KB) | **Low/Medium** — Cross-service review delegation (`pod-shipping` sign-off boundary) |

## Extracted Notes in `Generic SW practice` (`nb-mxgjifr4vk4`)

1. **依赖注入（DI / Guice）与多超时绑定实战**
2. **数据库与系统演进铁律：变更不可逆度、安全删表与 `updated_at` 反模式**
3. **AI-Assisted 工程工作流：Planning、多 Agent 隔离与迭代闭环**
4. **资深工程师的 PR 拆解、六步 Code Review 法与协作推进**
5. **Design Doc 写作、决策推进与跨团队对齐方法论**
6. **生产灰度发布（Staged Rollout）与监控先行实战套路**
