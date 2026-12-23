# Estimate Resource Cost (estimate-resource-cost)

A plugin for estimating the monthly infrastructure cost of new and existing data services at Faire — Redis caches, DynamoDB tables, and CockroachDB tables.

## What It Does

Turns a rough sizing question ("how much will this cache cost?", "what's the budget for this table?", "can we afford this?") into a grounded monthly cost estimate, using the same pricing assumptions and calculators across Redis, DynamoDB, and CockroachDB.

## Available Skills

### estimate-resource-cost

Estimate monthly infrastructure costs for software services including Redis caches, DynamoDB tables, and CockroachDB tables. Triggers on cost, sizing, and budgeting questions — even casual phrasings like "what will this cost us" or "is this expensive" — and runs the bundled calculators to produce a cost breakdown.

See [skills/estimate-resource-cost/SKILL.md](skills/estimate-resource-cost/SKILL.md) for full documentation.

## Plugin Structure

```text
plugins/estimate-resource-cost/
├── .claude-plugin/
│   └── plugin.json
├── .cursor-plugin/
│   └── plugin.json
├── skills/
│   └── estimate-resource-cost/
│       ├── SKILL.md
│       ├── scripts/
│       │   ├── cockroach_table_cost.py
│       │   ├── dynamo_table_cost.py
│       │   └── redis_cache_cost.py
│       └── tests/
└── README.md
```

## Setup

### Claude Code Plugin Installation

```text
/plugin marketplace add faire/shared-eng
/plugin install estimate-resource-cost@faire-shared-eng
/reload-plugins
```

### Cursor Plugin Installation

```text
/add-plugin estimate-resource-cost
```
