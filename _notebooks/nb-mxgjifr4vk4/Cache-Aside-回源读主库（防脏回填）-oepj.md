---
id: nmxhwozw5oepj
title: Cache-Aside 回源读主库（防脏回填）
summary: 带主动失效的缓存回源应读主库而非从库，避免主从复制延迟把旧快照重新写回缓存并锁死整个 TTL。
tags: [Cache-Aside, 主从复制延迟, 缓存一致性, 系统设计]
sourceTopic: mxf0cv6mk8k
sourceTitle: Faire商品跨服复制架构
sourceQa: mxhwbc3apcld
sourceThread: mxhpjl55fwcz
createdAt: "2026-12-10T18:44:26.165Z"
updatedAt: "2026-12-10T18:44:26.165Z"
---

## 核心定位

在 **Cache-Aside（旁路缓存）** + **Post-Commit Invalidation（事务提交后主动删缓存）** 架构中，缓存未命中（Cache Miss）回源查库必须走 **Primary（主库）** 而非 **Replica（从库）**。核心目的是消除 **Replication Lag（主从复制延迟）** 窗口内的「脏回填」，避免主动失效彻底白干。

## 结构骨架

- **踩坑时序（回源读 Replica 如何导致失效白做）**：
  1. `Write -> Primary`：写事务在主库提交新状态（例如某开关从 `false` 变为 `true`）。
  2. `Post-Commit Delete -> Cache`：提交成功后立刻删除对应缓存 Key，试图让读请求「马上看到最新值」。
  3. `Cache Miss -> Read Replica`：删完缓存的瞬间有读请求打进来，扑空缓存后去查从库；此时主从尚未追平，从库返回几毫秒～几秒前的旧快照 `false`。
  4. `Stale Backfill -> Cache`：读请求把旧值 `false` 按完整 **TTL（过期时间）** 写回缓存，错误状态被锁死一整段 TTL，主动失效形同虚设。
- **标准解法（回源切 Primary Read-Only）**：
  - `Cache Miss -> Read Primary`：回源直接查主库（只读事务），确保读到刚提交的最新值 `true` 并写回缓存。
  - 正常流量全被前置缓存（如 Redis）挡住，主库仅承担极低频的回源查询。

## 关键权衡（Tradeoffs）

| 维度 | 回源读 Replica（从库） | 回源读 Primary（主库） |
| :--- | :--- | :--- |
| **主动失效后的新鲜度** | 差：延迟窗口内易被旧快照脏回填，锁死整个 TTL | 好：删缓存后首次回源即拿最新值，真正「立刻生效」 |
| **主库读取压力** | 最低 | 极低：前置缓存吸收了绝大部分读流量，仅 miss 时回源 |
| **适用前提** | 不做主动失效、允许最终一致、纯靠短 TTL 兜底 | 做了 Post-Commit 主动失效、要求写后立即可见 |

## 避坑与边界

- **Negative Caching（负缓存 / 缓存 `false` 或空值）放大灾难**：新建或刚启用的记录，一旦在从库追平前被读成「不存在」写进缓存，整个 TTL 期间新资源都会被误判不可用；反过来，刚下线/解绑的资源也会继续被放行到 TTL 过期。
- **Follower Reads（从节点历史快照读）更容易触发**：像 CockroachDB 等分布式数据库的从库读，常故意读取几秒前的历史时间戳快照来给主节点减压；这个时间窗比传统 MySQL 异步复制更大、更稳定命中，千万别拿它做失效后的缓存回源。
- **防缓存穿透/击穿要配套**：回源切主库的前提是缓存命中率高；如果热点 Key 大量同时失效或恶意查不存在的 Key，仍需配合互斥锁/合并回源（Singleflight）保护主库。

## 10 秒自测

1. **已经做了「事务提交后删缓存」，为什么回源读从库还是会让旧数据存活整整一个 TTL？**
2. **把缓存回源全切到读主库，为什么通常不会压垮主库？**

<details><summary>点击核对要点</summary>

1. 删缓存只清空了旧值，如果紧接着的 Cache Miss 在主从追平前读了从库，就会把从库的旧快照当成「最新查库结果」重新塞回缓存，并重新计时完整 TTL。
2. 因为缓存本身挡在前面，绝大多数读请求都在缓存层直接返回；只有在 Key 过期或刚被主动失效时才会有零星回源请求打到主库，流量极低，换来的是彻底消除脏回填竞态。

</details>

<!-- vl-svg-start -->
<svg viewBox="0 0 600 384" xmlns="http://www.w3.org/2000/svg"><defs><marker id="a" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M 0 1 L 10 5 L 0 9 z" style="fill:var(--ink-2)"/></marker></defs><g><rect x="16" y="14" width="136" height="66" rx="8" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.6"/><text x="26" y="36" font-size="13" font-weight="bold" style="fill:var(--ok)">Primary（主库）</text><text x="26" y="54" font-size="12.5" style="fill:var(--ink)">已提交新凭证</text><text x="26" y="70" font-size="12" style="fill:var(--ink-2)">并刚把 Redis 删空</text><rect x="164" y="14" width="138" height="66" rx="8" stroke-dasharray="5,4" style="fill:var(--paper);stroke:var(--ink-3);stroke-width:1.5"/><text x="174" y="36" font-size="13" font-weight="bold" style="fill:var(--ink-2)">Replica（从库）</text><text x="174" y="54" font-size="12.5" style="fill:var(--r-contrast)">落后几秒还没同步</text><text x="174" y="70" font-size="12" style="fill:var(--ink-2)">里面仍是旧数据</text><rect data-step="1-1" x="12" y="10" width="294" height="74" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="1"><text x="320" y="36" font-size="15" style="fill:var(--ink)">主库刚提交新凭证，监听器也</text><text x="320" y="58" font-size="15" style="fill:var(--ink)">刚把 Redis 删空；但从库还落后几秒。</text></g><g data-step="2"><rect x="16" y="104" width="286" height="52" rx="8" style="fill:var(--accent-soft);stroke:var(--accent);stroke-width:1.6"/><text x="28" y="125" font-size="13" font-weight="bold" style="fill:var(--accent)">filterFbfBrands 此时进来查询</text><text x="28" y="145" font-size="13" style="fill:var(--ink)">Redis 刚被删空，必须回库查一次</text><rect data-step="2-2" x="12" y="100" width="294" height="60" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="2"><text x="320" y="124" font-size="15" style="fill:var(--ink)">就在从库还没追上的这几秒里，</text><text x="320" y="146" font-size="15" style="fill:var(--ink)">filterFbfBrands 扑空 Redis，去查库。</text></g><g data-step="3"><line x1="159" y1="156" x2="159" y2="180" style="stroke:var(--r-contrast);stroke-width:1.8" marker-end="url(#a)"/><rect x="16" y="184" width="286" height="82" rx="8" style="fill:var(--paper);stroke:var(--r-contrast);stroke-width:1.8"/><text x="28" y="206" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">如果用 callReplicaReadOnly（查从库）</text><text x="28" y="228" font-size="13" style="fill:var(--ink)">读到旧快照，误以为品牌没绑定</text><text x="28" y="250" font-size="13" font-weight="bold" style="fill:var(--r-contrast)">把旧 false 写回 Redis 续满 10 分钟</text><rect data-step="3-3" x="12" y="180" width="294" height="90" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="3"><text x="320" y="204" font-size="15" style="fill:var(--ink)">若用 <tspan font-weight="bold">callReplicaReadOnly</tspan> 查从库，</text><text x="320" y="226" font-size="15" style="fill:var(--ink)">会读到旧快照，把旧的 false 重新</text><text x="320" y="248" font-size="15" style="fill:var(--ink)">写回 Redis 锁死 10 分钟，失效白做！</text></g><g data-step="4"><rect x="16" y="290" width="286" height="76" rx="8" style="fill:var(--sheet);stroke:var(--ok);stroke-width:1.8"/><text x="28" y="312" font-size="13" font-weight="bold" style="fill:var(--ok)">改用 callPrimaryReadOnly（查主库）</text><text x="28" y="334" font-size="13" style="fill:var(--ink)">直接读到刚刚 COMMIT 的最新凭证</text><text x="28" y="355" font-size="13" font-weight="bold" style="fill:var(--ok)">立刻缓存 true，真正做到即时生效</text><rect data-step="4-4" x="12" y="286" width="294" height="84" rx="10" style="fill:none;stroke:var(--marker);stroke-width:3"/></g><g data-say="4"><text x="320" y="310" font-size="15" style="fill:var(--ink)">改用 <tspan font-weight="bold">callPrimaryReadOnly</tspan> 查主库，</text><text x="320" y="332" font-size="15" style="fill:var(--ink)">直接读到刚提交的新凭证，立刻</text><text x="320" y="354" font-size="15" style="fill:var(--ink)">写入 true，主库压力也被缓存挡住。</text></g></svg>
<!-- vl-svg-end -->
