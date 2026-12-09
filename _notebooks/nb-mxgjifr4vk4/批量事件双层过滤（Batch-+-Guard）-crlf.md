---
id: nmxgjkjdocrlf
title: 批量事件双层过滤（Batch + Guard）
summary: 在批量事件消费中拆开批量 I/O 粗筛与单条内存门卫，既防 N+1 查询，又防子类重写时漏掉基类默认校验。
tags: [Template Method, Batch Processing, Event Consumer, N+1]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxgjid79vh27
sourceThread: mxgje51uxtc8
createdAt: "2026-12-09T19:49:16.956Z"
updatedAt: "2026-12-09T19:49:16.956Z"
---

## 核心定位

在批量事件消费者（Batch Event Consumer）的框架设计中，把过滤拆成 **Batch Pre-Filter（批量前置过滤）** 和 **Per-Item Guard（单条默认门卫）** 两层，本质是用 **Template Method（模板方法模式）** 做关注点分离：一边用整批查询消灭 **N+1 Query（N+1 查询）**，一边让子类扩展业务逻辑时**不可能顺手把基类的默认安全校验给覆盖丢了**。

## 结构骨架

框架基类固定执行顺序，把“整批查外部存储”和“单条看内存字段”拆到两个独立的 Hook（钩子方法）：

```text
Incoming Batch (N events)
  │
  ▼
1. preFilter(batch)       ── 子类按需重写：攒够一整批，1 次批量查 DB / Redis，筛掉无关数据
  │
  ▼
2. shouldConsume(event)   ── 基类提供默认实现：纯内存检查单条字段（如跳过未就绪/中间态记录）
  │
  ▼
3. process(validEvents)   ── 真正执行业务消费逻辑
```

- **Stage 1 · `preFilter(events)`（批量粗筛）**：面向 `List<Event>`。专门承载需要外部 I/O 的判断（查缓存、查从库、查业务开关），把 $N$ 次网络往返压成 $1$ 次批量查询。
- **Stage 2 · `shouldConsume(event)`（单条细筛 / 默认门卫）**：面向单个 `Event`。专门承载框架级的纯内存不变式（Invariant），比如丢弃处于中间态或字段不合法的事件；子类通常**不需要重写**。

## 关键权衡（Tradeoffs）

| 方案 | I/O 性能（N 条事件） | 继承安全性（防漏默认规则） | 适用场景 |
| :--- | :--- | :--- | :--- |
| **拆成 `preFilter` + `shouldConsume`** | **1 次批量查询** | **高**：子类只覆写 `preFilter`，基类默认门卫自动生效 | 批量消费框架、需查外部存储且有通用过滤规则 |
| 全塞进 `shouldConsume(event)` | $N$ 次单条查询（N+1 灾难） | 高 | 仅适合 100% 纯内存、无外部 I/O 的简单判断 |
| 全塞进 `preFilter(events)` | 1 次批量查询 | **低**：子类重写时极易忘记调 `super.preFilter()` | 几乎不推荐，除非基类完全没有任何默认过滤规则 |

## 避坑与边界

- **误区 1：以为两层过滤是“多此一举、筛了两遍”**  
  它们不是按“粗/细”重复干活，而是按**职责和成本**拆开：`preFilter` 管业务相关的批量 I/O，`shouldConsume` 管框架兜底的单条内存规则，两者互补不重叠。
- **误区 2：把默认规则写进 `preFilter`，指望子类记得调 `super`**  
  在多人协作的代码库里，靠开发者自觉补一句 `super.preFilter(events)` 非常脆弱，一旦漏写就会把本该跳过的脏数据放进下游。把默认规则独立成 `shouldConsume` 是典型的 **Pit of Success（防呆设计）**。
- **边界：别在 `shouldConsume` 里偷偷发网络请求**  
  框架会对 batch 里的每条事件循环调用 `shouldConsume`，只要里面混进一次 DB/RPC 调用，瞬间就会退化成 N+1 查询瓶颈。凡是带 I/O 的过滤，一律放进 `preFilter`。

## 10 秒自测

1. 为什么不直接把基类的默认过滤写进 `preFilter`，让子类重写时调 `super.preFilter()` 就好？
<details><summary>点击核对要点</summary>
依赖人工记得调 <code>super</code> 极易遗漏，漏写就会静默破坏基类的安全兜底；拆出独立的 <code>shouldConsume</code> 钩子后，子类只管覆写 <code>preFilter</code> 做批量 I/O，默认门卫由框架自动串联，永远不会丢。
</details>

2. 如果某条过滤规则既需要看事件字段，又需要查一次数据库，应该放哪一层？
<details><summary>点击核对要点</summary>
放进 <code>preFilter(events)</code>。先在内存里提取出整批事件需要的 ID，再用 1 次批量 DB / Redis 查询拿回状态并过滤，严禁把 I/O 放进单条循环的 <code>shouldConsume</code> 里。
</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 300 226" xmlns="http://www.w3.org/2000/svg"><defs><marker id="arr" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse"><path d="M0,1 L9,5 L0,9 z" style="fill:var(--ink-2)"/></marker></defs><rect x="12" y="10" width="276" height="58" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="24" y="32" font-size="13" font-weight="bold" style="fill:var(--ink)">preFilter（整批合并做外部查询）</text><text x="24" y="52" font-size="13" style="fill:var(--ink-2)">100 条只查 1 次缓存或从库，挡掉 99%</text><line x1="150" y1="68" x2="150" y2="88" style="stroke:var(--ink-2);stroke-width:1.5" marker-end="url(#arr)"/><rect x="12" y="90" width="276" height="58" rx="8" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="24" y="112" font-size="13" font-weight="bold" style="fill:var(--ink)">shouldConsume（基类自带单条规则）</text><text x="24" y="132" font-size="13" style="fill:var(--ink-2)">纯内存逐条筛，自动挡掉待翻译事件</text><line x1="150" y1="148" x2="150" y2="168" style="stroke:var(--ink-2);stroke-width:1.5" marker-end="url(#arr)"/><rect x="12" y="170" width="276" height="44" rx="8" style="fill:var(--paper);stroke:var(--ok);stroke-width:1.5"/><text x="24" y="197" font-size="13" font-weight="bold" style="fill:var(--ink)">留下的事件去重后，才开数据库事务</text></svg>
<!-- vl-svg-end -->
