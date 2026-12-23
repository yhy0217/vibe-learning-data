# Faire backend caches — incident / optimization stories

- [#192762](https://github.com/Faire/backend/pull/192762) — Brand page post ranking: shrink cached payload (tokens + smaller enrichment); large
  Redis/memory wins.
- [#220341](https://github.com/Faire/backend/pull/220341) — `CachedNavigationTreeNodesProvider`: value growth exceeded max size; simplified stored object.
- [#222432](https://github.com/Faire/backend/pull/222432) — Navigation tree criteria cache: too many Redis gets / huge payloads; re-keyed to
  criteria-centric structure.
- [#223291](https://github.com/Faire/backend/pull/223291), [#224556](https://github.com/Faire/backend/pull/224556) — Miss-rate and latency follow-ups from navigation/cache changes.

Slack threads referenced in Notion (nexus incidents, compression, etc.) are not reproduced here; search
internal Slack by PR or cache name if needed.
