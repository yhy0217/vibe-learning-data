---
id: nmxi0d68ro1eo
title: 强类型参数设计（Typed Params）
summary: 用专属强类型 Schema（如 Protobuf）替代 Map 传参，让框架统一反序列化与声明式校验，消除手工解析与拼写风险。
tags: [API 设计, 强类型校验, Protobuf, 工程实践]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxhzdg2uiv8u
sourceThread: mxf0y9hd00a8
sourceSelection: "Kevin 建议为每个过滤器定义一个专属的 Protobuf Message，请求里传 filterParamsJson，接口里声明 val parametersClass: KClass<M>——框架收到 JSON 自动反序列化，直接复用 Faire 现成的 Proto Validator 做强类型校验。"
createdAt: "2026-12-10T20:27:12.987Z"
updatedAt: "2026-12-10T20:27:12.987Z"
---

## 核心定位

在插件化或策略模式（Strategy Pattern）接口中（如通用过滤器、任务处理器），如果用 `Map<String, String>` 传递动态参数，调用方拼错 key 只能在运行时暴露，且每个实现类都要重复手写拆字符串、判空、查上限的样板代码。

**本质**：在**传输边界保持通用**（传统一的字符串载荷），在**实现边界收紧为强类型 Schema**（每个实现类绑定专属 Protobuf Message / DTO），把反序列化和校验全部上收到框架层统一完成。

## 结构骨架

- **契约层（Interface Contract）**：通用接口引入泛型 `<M>`，声明 `val parametersClass: KClass<M>`，删掉子类各自维护的 `validateParameters()`。
- **传输层（Transport Boundary）**：公共 RPC / HTTP 请求保持稳定，只传 `handlerName`（策略名）+ `paramsJson`（参数 JSON），新增策略无需改动公共 API 签名。
- **框架层（Auto Deserialization & Validation）**：
  1. 按 `handlerName` 路由到具体实现类。
  2. 读取 `parametersClass`，自动将 `paramsJson` 反序列化为强类型实例 `M`。
  3. 自动调用现成的 **Declarative Validator（声明式校验器，如 Proto Validator / Bean Validation）**，不合法直接 400 拦截。
- **业务层（Handler Execution）**：实现类直接接收已校验的强类型对象 `params: M`，零手工解析、零类型强转。

```kotlin
interface NamedHandler<M : Message> {
    val parametersClass: KClass<M>
    fun handle(params: M) // 框架已完成反序列化与规则校验
}
```

## 关键权衡（Tradeoffs）

| 方案 | 类型安全与文档性 | 校验复用度 | 新增策略成本 | 适用场景 |
| :--- | :--- | :--- | :--- | :--- |
| **`Map<String, String>`** | 差（key 易拼错、无自描述） | 低（每个子类手写校验） | 极低 | 极简透传、临时脚本 |
| **`paramsJson` + 专属 Schema（推荐）** | 强（Schema 即契约） | 高（框架统一走 Validator） | 低（只加新 Message + 实现类） | 可扩展平台、多策略通用接口 |
| **公共 API 穷举字段** | 强（编译期全检查） | 高 | 高（每次扩展都要改公共接口） | 策略固定且极少新增的场景 |

## 避坑与边界

- **别把「接口通用」等同于「内部弱类型」**：外部入口为了扩展性可以接收 `paramsJson`，但一旦进入框架路由就应立刻转成强类型，不要让 `Map<String, String>` 渗透到业务逻辑里。
- **消除冗余元数据（Single Source of Truth）**：既然接口已经声明了核心类型（如 `entityClass`、`parametersClass`），凡是框架能通过反射或元信息自动推导的配置（如实体主键列名），就不要让每个子类重复手写，避免配置与定义漂移。
- **小心静默忽略未知字段**：JSON 反序列化为 Protobuf / DTO 时，高危或写操作接口应显式拒绝未知字段（Reject Unknown Fields），防止调用方字段名拼错却被静默丢弃、导致条件失效。

## 10 秒自测

1. 既然外部请求传的还是 `paramsJson` 字符串，为什么比 `Map<String, String>` 更安全、更省代码？
2. 如果接口已经要求子类提供 `entityClass`，再让子类手写 `primaryKeyName` 有什么工程隐患？

<details>
<summary>点击核对要点</summary>

1. **契约明确 + 校验上收**：`paramsJson` 只是传输载体，框架拿到后立刻按 `parametersClass` 反序列化并交给声明式 Validator 统一校验（非空、长度、格式、上限一次搞定），子类不再写重复解析代码，且 Schema 本身就是调用方可读的强类型文档。
2. **违反单一事实来源（SSOT）**：主键名本就是实体定义的一部分，框架可直接从 `entityClass` 的元信息自动推导；要求子类手写不仅冗余，还会在实体重构时产生不一致的隐蔽 Bug。

</details>
