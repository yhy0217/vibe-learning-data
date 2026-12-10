---
id: nmxhpxfrc5bvl
title: Post-Commit 自动缓存失效模式
summary: 把“发现数据变更”交给 ORM 监听兜底，把“删除缓存”推迟到事务提交后执行，兼顾防漏删、防回滚误删与防脏读。
tags: [Cache Invalidation, Transaction, ORM Listener, System Design]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxhpv3bj6h7w
sourceThread: mxhpjl55fwcz
createdAt: "2026-12-10T15:35:02.664Z"
updatedAt: "2026-12-10T15:35:02.664Z"
---

## 核心定位
解决工程里两个高频痛点：**写入口一多就容易漏删缓存**，以及**在数据库事务还没提交时提前删缓存导致脏数据写回**。本质是把「发现数据变了」和「真正去删缓存」拆成两步自动联动：数据层负责统一兜底，事务提交钩子负责卡准生效瞬间。

## 结构骨架
以常见的 `ORM Entity Listener` + `Transaction Synchronization` 为例，数据流分三步走：

1. **变更捕获层：Entity Listener（实体持久化监听器，如 Hibernate Listener / JPA 回调）**
   - 在数据库访问层统一拦截目标表的 `INSERT / UPDATE / DELETE`。
   - **关键动作**：此时事务还没提交，**绝不当场删缓存**，只往当前事务上下文里登记一个 `Post-Commit Task（事务提交后待办任务）`。
2. **执行触发层：Post-Commit Hook（事务提交后钩子）**
   - 若事务 **Rollback（回滚）**：待办直接作废，缓存不受影响，避免无谓的缓存击穿。
   - 若事务 **Commit（提交）**：新数据在数据库对外可见的瞬间，自动执行待办并 `DEL` 旧缓存。
3. **读路径自愈：Cache-Aside（旁路缓存回源）**
   - 后续读请求进来发现缓存已空（Cache Miss），回库查到刚提交生效的新值并重新写入缓存，消除等待 TTL 过期前的“状态盲窗”。

```text
任意写入口 -> 开启 Transaction -> 修改 DB
  -> Entity Listener 自动拦截 -> 登记 Post-Commit Task（暂不删缓存）
  -> Transaction COMMIT 生效 -> 自动执行 Task -> DEL Cache Key
  -> 下次读请求 Cache Miss -> 查库拿新值 -> 回填缓存
```

## 关键权衡（Tradeoffs）

| 方案 | 优点 | 缺点 / 边界 | 适用场景 |
| :--- | :--- | :--- | :--- |
| **业务代码手动删缓存** | 直观好懂、无框架隐式逻辑 | 写入口分散时极易漏删，新人改表常不知道有缓存 | 写入口极少（1~2 处）的简单模块 |
| **Entity Listener + Post-Commit** | **自动兜底防漏删**；严格对齐事务可见性；改造成本低 | 绕过 ORM 的原生 SQL / 批量更新不触发；删缓存失败无法回滚 DB | 写入口多、统一走 ORM 的单体或微服务 |
| **CDC（如 Debezium + Binlog）** | 彻底解耦业务代码，原生 SQL 也能捕获，支持异步重试 | 链路和运维更重，存在毫秒~秒级异步延迟 | 多服务共写同一张表、对强一致兜底要求极高的场景 |

## 避坑与边界
- **为什么不能在事务里当场删缓存？**
  1. **防并发写回旧值（Dirty Cache）**：事务还没 Commit 就删缓存，此时若有并发读请求进来 Cache Miss，回库读到的仍是未提交前的旧值，并顺手把旧值塞回缓存——等事务提交后，缓存里就锁死了一条脏数据，直到 TTL 过期。
  2. **防回滚误删**：事务后续报错回滚，缓存却已经被清掉，白白增加数据库压力。
- **ORM Listener 的覆盖盲区**：直接执行原生 SQL（Native SQL）、Bulk Update（批量更新语句）或跨服务直连 DB 修改数据时，可能**不会触发 ORM 实体事件**，导致缓存漏删。
- **删缓存本身也可能失败**：DB 事务提交后，若调用 Redis 遇到网络抖动失败，数据库无法回滚。因此缓存仍需设置合理的 **TTL（过期时间）** 做最终兜底，核心链路可配合异步重试。

## 10 秒自测
1. **如果在数据库事务 COMMIT 之前就先删了 Redis，最危险的并发问题是什么？**
   <details><summary>点击核对要点</summary>在删缓存到事务正式提交的间隙里，并发读请求会触发 Cache Miss 并从数据库读到尚未更新的旧值，然后把旧值重新写回 Redis；等事务提交后，缓存里反而留下了一条要等 TTL 过期才会消失的脏数据。</details>
2. **为什么说这套机制能降低团队协作中的“漏删缓存”风险？**
   <details><summary>点击核对要点</summary>它把缓存清理从“靠写业务的人自觉记得”下沉到了 ORM 数据层。以后不管谁新增后台修复、状态切换或重置入口，只要通过 ORM 改了底层表，事务提交后都会自动清掉旧缓存。</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 600 452" xmlns="http://www.w3.org/2000/svg"><defs><marker id="a" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink-2)"/></marker></defs><g><rect x="18" y="16" width="280" height="60" rx="8" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.5"/><text x="30" y="39" font-size="13" font-weight="bold" style="fill:var(--ink)">FbfBrandReplicationCache</text><text x="30" y="60" font-size="13" style="fill:var(--ink-2)">记录着：品牌 A 不是 FBF（false）</text><rect data-step="1-1" x="14" y="12" width="288" height="68" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="1"><text x="324" y="36" font-size="15" style="fill:var(--ink)">品牌 A 刚入驻前，Redis 里</text><text x="324" y="58" font-size="15" style="fill:var(--ink)">已经缓存了它不是 FBF（false）。</text></g><g data-step="2"><rect x="18" y="96" width="280" height="150" rx="10" stroke-dasharray="5,4" style="fill:var(--sheet);stroke:var(--accent);stroke-width:1.5"/><text x="30" y="115" font-size="12.5" font-weight="bold" style="fill:var(--accent)">数据库事务（Transaction · 进行中）</text><rect x="30" y="125" width="256" height="46" rx="7" style="fill:var(--sheet);stroke:var(--ink);stroke-width:1.5"/><text x="42" y="144" font-size="13" font-weight="bold" style="fill:var(--ink)">写入 DbFulfillmentCredentials</text><text x="42" y="162" font-size="13" style="fill:var(--ink-2)">不管哪个业务入口写库都会经过它</text><rect data-step="2-2" x="26" y="121" width="264" height="54" rx="9" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="2"><text x="324" y="118" font-size="15" style="fill:var(--ink)">品牌绑定 ShipBob，代码开启</text><text x="324" y="140" font-size="15" style="fill:var(--ink)"><tspan font-weight="bold">Transaction（数据库事务）</tspan></text><text x="324" y="162" font-size="15" style="fill:var(--ink)">写入新凭证，此时还没真正提交。</text></g><g data-step="3"><line x1="158" y1="171" x2="158" y2="186" style="stroke:var(--ink-2);stroke-width:1.5" marker-end="url(#a)"/><rect x="30" y="189" width="256" height="46" rx="7" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.5"/><text x="42" y="208" font-size="13" font-weight="bold" style="fill:var(--accent)">Hibernate Listener 自动触发</text><text x="42" y="226" font-size="13" style="fill:var(--ink)">挂上 Post-Commit 待办：删缓存</text><rect data-step="3-3" x="26" y="185" width="264" height="54" rx="9" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="3"><text x="324" y="196" font-size="15" style="fill:var(--ink)"><tspan font-weight="bold">Hibernate Listener</tspan> 自动拦截，</text><text x="324" y="218" font-size="15" style="fill:var(--ink)">不当场删缓存，而是先贴一张</text><text x="324" y="240" font-size="15" style="fill:var(--ink)"><tspan font-weight="bold">Post-Commit Task</tspan> 待办纸条。</text></g><g data-step="4"><rect x="236" y="22" width="54" height="22" rx="5" style="fill:var(--ok)"/><text x="244" y="37" font-size="12.5" font-weight="bold" style="fill:var(--sheet)">已删除</text><line x1="158" y1="246" x2="158" y2="268" style="stroke:var(--ok);stroke-width:1.8" marker-end="url(#a)"/><text x="166" y="262" font-size="12.5" font-weight="bold" style="fill:var(--ok)">COMMIT 成功</text><rect x="18" y="271" width="280" height="56" rx="8" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.5"/><text x="30" y="293" font-size="13" font-weight="bold" style="fill:var(--ok)">执行 Post-Commit Task</text><text x="30" y="313" font-size="13" style="fill:var(--ink)">立刻删掉 Redis 里的旧 false</text><rect data-step="4-4" x="14" y="267" width="288" height="64" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="4"><text x="324" y="284" font-size="15" style="fill:var(--ink)">等事务真正 <tspan font-weight="bold">COMMIT</tspan> 生效，</text><text x="324" y="306" font-size="15" style="fill:var(--ink)">待办自动执行，把旧 false 删掉；</text><text x="324" y="328" font-size="15" style="fill:var(--ink)">既防回滚误删，也防并发写回旧值。</text></g><g data-step="5"><line x1="158" y1="327" x2="158" y2="352" style="stroke:var(--ok);stroke-width:1.8" marker-end="url(#a)"/><rect x="18" y="355" width="280" height="78" rx="8" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.5"/><text x="30" y="377" font-size="13" font-weight="bold" style="fill:var(--ink)">M1.4 存量回填事件进入 Gate 1</text><text x="30" y="398" font-size="13" style="fill:var(--ink-2)">Redis 没命中，回库查到刚提交的新凭证</text><text x="30" y="419" font-size="13" font-weight="bold" style="fill:var(--ok)">刷新缓存为 true，老商品顺利入库</text><rect data-step="5-5" x="14" y="351" width="288" height="86" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="5"><text x="324" y="374" font-size="15" style="fill:var(--ink)">紧接着 M1.4 回填老商品经过门卫，</text><text x="324" y="396" font-size="15" style="fill:var(--ink)">Redis 已空，门卫回库查到刚生效的</text><text x="324" y="418" font-size="15" style="fill:var(--ink)">新凭证，刷新为 true 并顺利放行。</text></g></svg>
<!-- vl-svg-end -->
