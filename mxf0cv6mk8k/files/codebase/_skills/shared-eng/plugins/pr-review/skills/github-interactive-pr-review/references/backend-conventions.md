# Backend Conventions

Kotlin/JPA conventions specific to the `Faire/backend` repository. Do not flag these patterns during review.

## Null safety

- `!!` on RPC responses is acceptable when we control the RPC
- `!!` after a validation filter (e.g. `isValidRequestItem`) is acceptable
- Prefer `.getValue(key)` over `map[key]!!` for map lookups
- `requireRequestNotNull` is for HTTP/RPC endpoint request validation; `requireNotNull` is for general code

## Proto

- Proto fields are always optional (org-wide standard for frontend compatibility)

## Reviewer roles

- `backend-product-owners` — subject-matter expert review
- `kotlin-reviewer` — style and language review
- `catalogs` — domain SME review
