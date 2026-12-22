# Agent guidance for misk-core/misk-mcp/

This project is a temporary copy of upstream `misk-mcp` (see `README.md`). Do not modify it outside the accepted
changes bullet below.

- Do not edit, add, rename, or delete files under `src/main/`, and do not change its behaviour, APIs, logging,
  or metrics, except as allowed by the accepted changes bullet below.
- Do not fix Faire-specific review findings, lint findings, or bugs by changing the copy. Handle Faire-specific logic
  in the calling code (for example `brand-mcp` or `release-tool`).
- Do not apply repo-wide refactors, renames, or formatting sweeps here.
- **Accepted changes:** deleting the project once the Misk pin allows the published artifact (the steps are in
  `README.md`), a deliberate re-sync from upstream that updates the version in `README.md` and the file headers, or an
  upstream-clean patch (`misk.mcp.*` only, zero `com.faire.*` imports) recorded in `README.md` and paired with an
  upstream `cashapp/misk` PR.
- Tests under `src/test`, `src/integrationTest`, and `src/testFixtures` exist only to prove the copy links against
  the pinned Misk and to cover accepted changes; do not extend them with Faire-specific product coverage.
