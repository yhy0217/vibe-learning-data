# Path uniqueness & shadowing

Jersey matches root resources **most-specific-first**. A more-specific parametric root can silently swallow
another class's endpoints and return `404`s at runtime.

Conflict **rules** live in one place: `HttpPathConflictDetector` (`core/core-webserver` test fixtures). Two
**runners** remain because discovery differs by framework — they are not duplicate logic:

| Runner                                                     | Discovers                    | Where it runs           |
| ---------------------------------------------------------- | ---------------------------- | ----------------------- |
| `UniqueApiPathsTest` → `ApiPathConflictDetector`           | Jersey `@Path` resources     | Monolith only           |
| `ServiceBindingBaseTest` → `WebActionPathConflictDetector` | Bound Misk `WebActionEntry`s | Every extracted service |

Do not remove or skip the `ServiceBindingBaseTest` path-uniqueness check when extracting a service. The monolith
does not extend that base class (and serves APIs via Jersey), so `UniqueApiPathsTest` must stay.

Both runners feed the shared detector. Jersey enables all checks (duplicate roots, duplicate methods, foreign-root
shadowing, parametric root-prefix shadowing). Misk runs duplicate/ambiguous method-path checks only (including
synthetic HEAD for GET, and the synthetic JSON `POST` Misk creates for unary `@WireRpc` actions).

Jersey-only checks stay off for Misk on purpose: Misk matches by HTTP method first and prefers more path segments, so
class-root / parametric-prefix shadowing from Jersey would false-positive on idiomatic nested WebActions (verified on
catalogs). There is no safe 1:1 Misk mapping of those Jersey routing bugs — the transferable UniqueApiPaths failure
modes are regex-equivalent duplicate HTTP paths and overlapping path templates.

- **Parameter names don't disambiguate.** `{brandToken}` and `{supplier_token}` compile to the same default param
  regex segment. Two routes that differ only by parameter name are a **duplicate**, not two routes.
  Misk's built-in identical-routing check compares exact path _strings_, so param-name-only duplicates still need
  `WebActionPathConflictDetector` (wired into `ServiceBindingBaseTest`).
- **Overlapping param regexes are also conflicts.** `{token:.+}` and `{id}` compile to _different_ regex strings, but
  both can match `/api/items/abc` at runtime. The shared detector flags **plain vs constrained** (and `.+`) overlaps as
  **ambiguous** path templates. Two explicitly constrained patterns on the same shape (e.g. `{id:[0-9]+}` vs
  `{code:[a-z]+}`, or intentional legacy matchers) are left to framework specificity.

```kotlin
// ❌ WRONG — both compile to /api/brands/([^/]+?)/categories, one shadows the other
@Path("/api/brands/{brandToken}/categories") class A { ... }
@Path("/api/brands/{supplier_token}/categories") class B { ... }
```

```kotlin
// ❌ WRONG — same collision for Misk WebActions (caught by ServiceBindingBaseTest)
@Get("/api/brands/{brandToken}/categories") fun a() { ... }
@Get("/api/brands/{supplier_token}/categories") fun b() { ... }
```

```kotlin
// ❌ WRONG — different compiled regexes, but both match /api/items/abc (ambiguous)
@Get("/api/items/{token:.+}") fun a() { ... }
@Get("/api/items/{id}") fun b() { ... }
```

- **A parametric root shadows less-specific siblings (Jersey).** If `/api/product/{token}` is a root resource, it
  captures the entire `/api/product/{token}/...` space. Endpoints for that space that live on a _less-specific_ root
  (e.g. methods hanging off `/api/product`) will 404 — Jersey routes to the more-specific `/api/product/{token}`
  root first and never falls through. Misk more-segments-wins, so the shared detector does not apply this check to
  WebActions.

```kotlin
// ❌ WRONG — ProductPromoApi's /{token}/product-promo-messages is shadowed by the {token} root
@Path("/api/product/{token}") class ProductRootApi { ... }          // more specific root — wins
@Path("/api/product") class ProductPromoApi {
    @GET @Path("/{token}/product-promo-messages") fun list(...) { } // never reached → 404
}
```

- **✅ Keep related endpoints on the owning root.** Add methods to the class that already roots the URI space
  instead of introducing a new overlapping root. This is the exact regression that broke
  `GET /api/product/{token}/product-promo-messages`.
- **Interfaces and inheritance count.** A `@Path` on an implemented interface, and endpoint methods inherited from a
  base class, are both honored at runtime. `UniqueApiPathsTest` (via `ApiPathConflictDetector`) resolves these too, so
  don't assume a route is invisible just because the annotation isn't on the concrete class.

If `UniqueApiPathsTest` or `ServiceBindingBaseTest`'s path-uniqueness check fails after adding an endpoint, it is
almost always a real collision — rename/relocate the route onto the existing owner rather than suppressing the check.
