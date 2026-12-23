# EKS (eks)

Plugin that wires Faire's [EKS MCP servers](https://awslabs.github.io/mcp/servers/eks-mcp-server/) into your workspace, one per cluster environment/region. Every server runs through the AWS EKS MCP proxy (`mcp-proxy-for-aws`) in **read-only** mode. No bundled skills — install the plugin to get the MCP connections only.

## What it provides

Read-only MCP access to Faire's Kubernetes clusters. Each server maps to an AWS profile in `~/.aws/eks-mcp-config` and the corresponding EKS MCP regional endpoint.

| Server               | Region         | AWS profile          |
| -------------------- | -------------- | -------------------- |
| `eks-production`     | `us-east-1`    | `eks-production`     |
| `eks-staging`        | `us-east-1`    | `eks-staging`        |
| `eks-staging2`       | `us-east-1`    | `eks-staging2`       |
| `eks-prerelease`     | `us-east-1`    | `eks-prerelease`     |
| `eks-ci`             | `us-east-1`    | `eks-ci`             |
| `eks-tools2`         | `us-east-1`    | `eks-tools2`         |
| `eks-dataproduction` | `us-east-1`    | `eks-dataproduction` |
| `eks-datastaging`    | `us-east-1`    | `eks-datastaging`    |
| `eks-stream`         | `us-east-1`    | `eks-stream`         |
| `eks-streamstaging`  | `us-east-1`    | `eks-streamstaging`  |
| `eks-production-eu`  | `eu-central-1` | `eks-production-eu`  |
| `eks-staging-eu`     | `eu-central-1` | `eks-staging-eu`     |
| `eks-prerelease-eu`  | `eu-central-1` | `eks-prerelease-eu`  |

All servers launch with `--read-only`, so the assistant can inspect cluster state but cannot mutate it.

## Prerequisites

- [`uv`](https://github.com/astral-sh/uv) installed (provides `uvx`, used to run `mcp-proxy-for-aws`).
- AWS credentials for the EKS MCP profiles configured at `/home/ubuntu/.aws/eks-mcp-config` (referenced via `AWS_CONFIG_FILE`).

> **Note:** `AWS_CONFIG_FILE` is hardcoded to `/home/ubuntu/.aws/eks-mcp-config` because this plugin is intended for **Cursor automation / cloud agent** hosts, where the home directory is `/home/ubuntu`. This path will **not** work for local users (whose home directory differs), and home-relative interpolation (`~`, `${userHome}`, `${HOME}`) is not reliably resolved for automations. Local users should point `AWS_CONFIG_FILE` at their own `~/.aws/eks-mcp-config`.

## Installation

**Cursor:**

```text
/add-plugin eks
```

**Claude Code:**

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install eks@faire-shared-eng
/reload-plugins
```

Your AWS IAM permissions govern what each server can access.

## Plugin structure

```text
plugins/eks/
├── .claude-plugin/
│   └── plugin.json   # Claude Code manifest
├── .cursor-plugin/
│   └── plugin.json   # Cursor manifest (inline mcpServers)
├── .mcp.json         # Claude Code MCP server config
└── README.md
```

## References

- [AWS EKS MCP server](https://awslabs.github.io/mcp/servers/eks-mcp-server/)
- [`mcp-proxy-for-aws`](https://pypi.org/project/mcp-proxy-for-aws/)
