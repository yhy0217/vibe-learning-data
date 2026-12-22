# [M1.1] Named Filtered Event Backfill RPC — All Comments & Discussions (9)

- **Page**: https://app.notion.com/p/4312efb5c25a80669745eee868634206
- **Total discussions**: 9 (open: 8, resolved: 1)

---

## 1. [Open] `There's no...ll brands.`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-80f8-a985-e42fff960c83/4322efb5-c25a-80b1-9d6b-001ceafb8aac`

**kevin.brightwell@faire.com** (2026-12-10T21:49:18.398Z):
idk that we need this, we typically just use the criteria for filtering

**hanyu.yao@faire.com** (2026-12-10T22:38:14.511Z):
added more details about the consideration in the bullet list below : )

**kevin.brightwell@faire.com** (2026-12-10T23:14:54.244Z):
seems like a *good* optimization, but an optimization to do after.

---

## 2. [Open] `named_enti...ll_service`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-8047-a7aa-c2e388189f14/4322efb5-c25a-8070-8b53-001cf228ad51`

**kevin.brightwell@faire.com** (2026-12-10T21:47:51.449Z):
Isn’t this also going to be used everywhere? 🙂

**kevin.brightwell@faire.com** (2026-12-10T21:48:34.297Z):
The service-specific messages should probably be part of the `<service>-client` projects though — but I’m not 100% on that

---

## 3. [Open] `5. Planned... / Roadmap`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-809e-96c4-ea069c504b60/4312efb5-c25a-802c-ae20-001c9f82e8b5`

**kevin.brightwell@faire.com** (2026-12-09T16:55:27.369Z):
these PRs aren’t quite right, there’s likely a graph here 🙂 and we should get the platform setup before we do the catalogs-specific stuff

---

## 4. [Open] `And for pr...→ optional`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-8026-bd72-cd376b6ba178/4322efb5-c25a-8079-b94f-001c0209843a`

**kevin.brightwell@faire.com** (2026-12-10T21:47:04.441Z):
don’t see any reason to not lean on the existing. unfortunately, it’ll still be a bit of a heavy request anyway as you’ll be pulling all the data from the row anyway 🙂 not a big deal to use the prefix that already exists.

---

## 5. [Open] `@AnyServiceAccess`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-8081-9614-d1ac4a38f03b/4322efb5-c25a-80e5-8c76-001c581ab23b`

**kevin.brightwell@faire.com** (2026-12-10T21:47:28.384Z):
if the existing EP has it, I think transitively it’s fine.

---

## 6. [Open] `Filtered B...NT query)?`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-8031-815c-c0bed7d5d694/4322efb5-c25a-8093-81ae-001cda86c8e4`

**kevin.brightwell@faire.com** (2026-12-10T21:48:51.503Z):
might not be required 🤷

---

## 7. [Open · Suggested Edit] `Always tar...estion 2).`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-803b-a91f-d299fa4845f7/43e2efb5-c25a-8188-9d88-001c9550c9bc`

**hanyu.yao@faire.com** (2026-12-22T14:58:33.295Z):
Reflects PR #339372 (`StartNamedEntityBackfillAction` normalizes `caller.service` by stripping `-web`/`-worker` suffixes) and PR #339354 (`TokenNamedPublishableEntityBackfill.validate` rejects `dryRun = true` and `excludedConsumerNames` with `ALL_SERVICES_UNSAFE`).

---

## 8. [Open · Suggested Edit] `Example ty...ce.proto):`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/e762efb5-c25a-8286-88bb-81f371cd201d/43e2efb5-c25a-81f4-b7de-001c998b8d91`

**hanyu.yao@faire.com** (2026-12-22T14:59:00.256Z):
Reflects PR #339384: `BrandBackfillFilterParams` lives in its own proto target `protos/src/main/proto/faire/catalogs/products/brand_backfill_filter_params.proto` (`java_package = "com.faire.catalogs.proto"`).

---

## 9. [Resolved] `repeated s...ze) = 50];`
- **Discussion ID**: `discussion://4312efb5-c25a-8066-9745-eee868634206/4312efb5-c25a-8088-9f1c-e8402dcfd8ae/4312efb5-c25a-8023-bf6f-001cbea699ed`

**kevin.brightwell@faire.com** (2026-12-09T16:47:24.792Z):
whats this for?

**hanyu.yao@faire.com** (2026-12-10T21:41:55.547Z):
added in comments
