---
id: nmxi511rh8u4x
title: 宽入口 + Self-Scoped 鉴权模式
summary: 通用平台接口的经典鉴权范式：入口放行合法内部服务免维护白名单，出口按真实身份锁死目标为自己，兼顾扩展与安全。
tags: [分布式系统, RPC 鉴权, 平台架构, Zero Trust]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxi4xyuuaziu
sourceThread: mxi4vfpq1wdv
sourceSelection: "为什么会有这个问题：通用平台 RPC 的经典两难——若用 @Authenticated(services=...) 写死白名单，以后每多一个服务要用回填都得改平台代码；若直接用 @AnyServiceAccess 放开又不锁死目标，服务 A 就能误触发回填去轰炸服务 B。所以标准解法是入口放宽（@AnyServiceAccess）+ 出口锁死（target = self）。"
createdAt: "2026-12-10T22:37:45.389Z"
updatedAt: "2026-12-10T22:37:45.389Z"
---

## 核心定位
解决通用平台型 RPC（如事件回填、定时任务、消息投递）在**扩展性**与**多租户安全（Multi-tenant Safety）**之间的经典两难：既不想每多一个接入方就改平台代码加白名单，又不能让服务 A 越权或误操作去轰炸服务 B。本质是**入口放宽认证（Open AuthN）+ 出口收紧作用域（Self-Scoped AuthZ）**。

## 结构骨架
- **Stage 1：Ingress AuthN（入口放宽）** -> 不写死静态服务白名单，放行所有经底层基础设施（如 **Service Mesh / mTLS**，例如 Linkerd）验明正身的合法内部服务（如 `@AnyServiceAccess`）。
- **Stage 2：Caller Extraction（提取不可伪造身份）** -> 服务端从传输层/网关注入的上下文（如 `Caller` Identity）读取真实调用方，**绝不听信**请求体（Request Payload）里客户端自己传的服务名。
- **Stage 3：Identity Normalization（身份归一化）** -> 剥离部署角色后缀（如 `-web`、`-worker`），把同一逻辑服务的不同进程统一映射到同一个逻辑身份。
- **Stage 4：Target Locking（出口锁死）** -> 强制把执行目标锁死为 `target = self`，将故障与误操作的**爆炸半径（Blast Radius）**严格隔离在调用方自身。

## 关键权衡（Tradeoffs）
| 鉴权方案 | 新服务接入成本 | 越权 / 误伤风险 | 适用场景 |
| --- | --- | --- | --- |
| **Static Allowlist（静态白名单）** | 高（每增一服务都要改平台并发布） | 低（仅名单内可调） | 极少数核心特权调用方 |
| **Open + Trust Payload（全放开且信入参）** | 极低 | 极高（服务 A 可误触轰炸服务 B） | 几乎不推荐用于有副作用的写接口 |
| **Open Ingress + Self-Scoped（本模式）** | 极低（新服务自助零改动接入） | 低（只能影响自己） | 通用平台自助式 RPC（回填、调度等） |

## 避坑与边界
- **别信 Request Body 里的目标字段**：哪怕都是内部可信服务，一次配置抄错或 Bug 就能让服务 A 把流量打到服务 B；唯一可信来源（Source of Truth）必须是基础设施层注入、调用方无法篡改的真实身份。
- **别漏掉身份归一化**：同一业务常拆为 `foo-web`、`foo-worker` 等多个部署单元，若直接拿原始身份锁死目标，可能导致不同角色间无法互相管理任务；需先做前缀/后缀归一化。
- **适用边界（跨服务代操作）**：若出现合法的“替别人操作”（如运维后台帮服务 B 触发回填），**不要**放开当前接口的 `target = self` 限制，而应单独拆分特权接口并配严格白名单或 RBAC。

## 10 秒自测
1. 既然内部服务都已经通过 Service Mesh 认证了，为什么还是不能信任请求体里传的 `target_service`？
2. 如果后续运维工具确实需要替其他业务服务执行回填，最稳妥的演进方式是什么？

<details><summary>点击核对要点</summary>
1. 认证只证明“它是合法内部服务”，不防误配置或代码 Bug；只有强制按不可伪造的 Caller 身份设 <code>target = self</code>，才能把爆炸半径锁死在调用方自己。<br>
2. 保持原自助接口的 <code>target = self</code> 不动，单独暴露一个特权/管理接口，并对其使用静态白名单或 RBAC 严格管控。
</details>
