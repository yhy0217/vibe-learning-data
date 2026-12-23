---
name: split-bazel-targets
description: >
  Split a monolithic Bazel kt_jvm_library target (one that compiles all source via glob(["**/*.kt"]))
  into smaller, parallel-friendly packages.
disable-model-invocation: true
metadata:
  id: 16d30c6a-1e5e-4edf-9a96-6719e3334ee0
  version: 3
  product_area: BAZEL
---

# Split Bazel Targets

Break a monolithic `kt_jvm_library` target into multiple smaller targets. Each new target is its own
Kotlin module and compiles independently, enabling Bazel to parallelize compilation.

No files need to move. Adding a `BUILD.bazel` file in an existing package directory creates a new
Bazel package boundary. The parent target's `glob` automatically stops including those files. The new
target compiles as a separate Kotlin module in parallel with the residual.

Because each Bazel target is a Kotlin module, `internal` declarations in one target are invisible to
another -- even if the files share the same Kotlin `package`. Splitting may require changing some
`internal` declarations to `public` where they're consumed across the new target boundary.

## Deliverable

A PR that extracts one package into its own `kt_jvm_library` target. The PR contains:

1. A new `BUILD.bazel` for the extracted target -- with deps, plugins, and visibility
2. The new target added to the `deps` of each target that genuinely references it - which may or
   may not include the residual; never via `exports`, and never for wiring alone
3. Any `internal` declarations changed to `public` where consumed across the new boundary, and any
   declarations that can now be narrowed back to `internal`
4. Test BUILD `associates` updated to point at the new target
5. Verification that `bazel build` succeeds on the new target, the residual, and the service binary,
   and that `bazel query` confirms the dependency actually moved

## Phase 0: Generate Artifacts

The generated artifact files are **throwaway work** — NEVER commit them. They exist only to inform
the split plan.

Run the analysis script to produce pre-computed artifacts:

```bash
python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py <service-dir>
```

Examples:

```bash
python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py search
python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py ads-server
python3 .agents/skills/split-bazel-targets/scripts/generate_artifacts.py payments --src-subdir src/main/kotlin
```

The script auto-discovers package roots and primary package prefix. It outputs TSV files to
`<service>/analysis/`:

| File                      | Purpose                                                |
| ------------------------- | ------------------------------------------------------ |
| `import_graph.tsv`        | Package-level dependency edges (depth-1 normalized)    |
| `import_graph_depth2.tsv` | Finer-grained dependency edges                         |
| `import_graph_raw.tsv`    | Per-package raw edges                                  |
| `cycles.tsv`              | Strongly connected components (depth-1)                |
| `cycles_depth2.tsv`       | Strongly connected components (depth-2)                |
| `internal_crossings.tsv`  | `internal` declarations consumed outside their package |
| `entities.tsv`            | Files with `@Entity` / persistence annotations         |
| `guice_modules.tsv`       | Guice module wiring map                                |
| `file_counts.tsv`         | Files per directory                                    |

## Splitting Criteria

### Primary Criterion: Functional Cohesion

Group code by **domain**, not by layer. Ask "what domain does this serve?" not "what type of code
is this?"

- Entities, queries, services, and modules for the same domain belong together
- Persistence entities should move to their domain target, NOT stay in a monolithic persistence
  package
- Example: `DbAdCampaign`, `AdCampaignQueries`, ads-related services -> all in the `ads` target

### Keep Together When

- Files serve the **same domain/feature**
- Files share **`internal` declarations** consumed across the boundary
- Files are bound in the **same Guice module**
- Files use **KSP-generated types from each other** (e.g., Yawn companions)
- Resulting target would be < 5 files

### Split When

- Package is **functionally cohesive** around a single domain
- Package has **zero or near-zero `internal` crossings** at its boundary
- **Test BUILD already exists** for the package (test structure is the natural roadmap)
- Package exceeds **~80 files**

### Target Size Guidelines

- Minimum: ~5 files (smaller creates excessive Bazel overhead)
- Sweet spot: 20-80 files
- Maximum initial: ~150 files

These sizes optimize for compilation parallelism. When the goal is instead to shrink what a test
compiles against - a unit test that `associates` a 150-file target to exercise two of them - a leaf
package below the minimum can still be worth extracting, because the payoff is the test's
dependency footprint rather than build fan-out. Say which goal you are optimizing for in the PR
description, and do not extract a small leaf that has no test and no consumer to benefit.

### One Extraction May Want Two Targets

An extraction is not always one target. When the package declares interfaces that consumers use and
implementations they do not, split it into an api target and an impl target in the same
`BUILD.bazel` - explicit src list for the api, `glob(exclude = <that list>)` for the impl - and
point each consumer at whichever it actually needs. Consumers of the interface then stop seeing the
implementations and their deps entirely, so adding a binding or a collaborator to an impl cannot
invalidate them. Look for a sibling package that already does this and mirror its shape.

Reach for it when consumers need only the interface AND the impl carries deps the interface does
not. Skip it when the impl's deps are a subset of the interface's (nothing to shed), or when the
whole package is a handful of files with a single consumer - two one-file targets to drop two small
deps is not worth the Bazel overhead. The api target does not need to be in `exports` on the impl
unless a consumer of the impl genuinely uses api types.

## Handling Cycles

Monoliths typically show one giant strongly connected component in the cycle report. Don't treat this
as a blocker. Most cross-boundary imports fall into categories that are mechanically fixable:

1. **Concrete class references where an interface exists.** A widely-imported concrete class that
   implements an interface is not real coupling -- it's an implementation detail leaking through
   injection sites. Change injection sites to depend on the interface type. If no interface exists,
   extract one to a shared `-api` module. Detect from artifacts: in `import_graph.tsv`, look for
   types in the root package with high import counts, then grep the importing files -- if every
   reference is a constructor parameter or `@Inject` field, it's this pattern.

2. **Config/constant enums that bundle unrelated concerns.** Large enum or object classes often have
   fields that cluster into non-overlapping sets by domain. Move each cluster into a domain-specific
   enum/object. Detect from artifacts: a config enum imported by 20+ packages looks hard, but grep
   each field individually -- if each field is used by only 2-3 files in one package, the coupling
   is shallow.

3. **Utilities used by a specific layer.** RPC helpers, shared test utilities, etc. These stay in the
   residual target; consumers depend on the residual for them.

4. **Wiring-only dependencies.** The module that `install()`s a DI module imports it. This is
   expected, but it belongs to the app/root wiring module, NOT to whatever residual you just split.
   If the only remaining reference from the residual to the extracted target is an `install(...)`,
   the residual does not need the dep at all - hoist the `install` to the topmost wiring module and
   drop it. Leaving it makes the residual, and every test that `associates` the residual, carry a
   target none of them use, which is the dependency the split was supposed to remove. Look at how
   already-extracted sibling targets are wired: if the root module installs each of their DI modules
   directly, the new target's module goes next to them.

**Key insight**: Import count does not equal coupling strength. Look at WHAT is imported, not just
HOW MANY imports exist.

### Classifying Boundary Crossings

For each import crossing a proposed boundary, classify it:

- **Interface exists or can be created?** -> Change consumer to use the interface
- **Config key that belongs with consumer's domain?** -> Move the key to a domain-specific config
- **Concrete class leaking through injection?** -> Change injection site to use the interface type
- **Genuinely shared type with no interface?** -> Stays in residual; extracted target depends on it

## What to Watch Out For

### `glob(["**/*.kt"])` Auto-Exclusion

Creating a `BUILD.bazel` in a subdirectory **automatically** carves those files out of the parent's
`glob`. Simultaneously add the new target as a `deps` entry in the parent, or compilation breaks.

### Never Use `exports` to Keep Consumers Compiling

When the extraction breaks a consumer, the tempting one-line fix is to add the new target to
`exports` on the target the consumer already depends on. Do not. `exports` puts the new target on
the compile classpath of every consumer of the exporting target, so it recreates the broad
transitive dependency the split exists to remove, and it hides which packages actually use the
extracted code - the consumer never has to declare it. Point each real consumer at the new target in
its own `deps` instead. One or two consumers naming it explicitly is the win; a re-export is the
split undone. The same reasoning applies to depending on an extracted target only to borrow its
transitive classpath.

### Explicit Src Lists Cannot Cross the New Package Boundary

`glob` auto-exclusion is silent, but a sibling target in the _same_ package that names files with an
explicit src list (a hand-maintained `_FOO_SRCS` for an api/impl split, for example) will fail
outright once those files move into a new Bazel package. Grep the package's `BUILD.bazel` for the
extracted files by name before building, remove those entries, and then check whether that sibling
target still needs a relationship to the new target at all - if none of its remaining sources
reference the extracted package, it needs neither a dep nor an export.

### `internal` Visibility

Splitting a Bazel target = new Kotlin module. `internal` members become invisible across targets.
Use `internal_crossings.tsv` to find boundaries with zero crossings (safest). Crossings require
changing declarations to `public` or moving code.

The reverse is also worth a pass, and is easy to miss: a declaration that was `public` only so a DI
module or helper elsewhere in the old target could name it can often be narrowed to `internal` once
that binder moves with the extraction. Widening a declaration to satisfy a module left behind in
the parent target is the wrong direction - move the wiring instead (see cycle category 4).

Do not conclude from `internal` plus ABI jars that an api/impl split buys nothing. They are weaker
than they look: consumers compile against an ABI jar that strips method _bodies_, so editing an
implementation's body already does not rebuild them - but the ABI jar still _contains_ every
`internal` class in the target, so adding or changing a member on an implementation, or on its DI
module, does change the ABI and does invalidate every consumer. Only moving the implementations to
a separate target removes them from the consumer's graph. Inspect the jar rather than reasoning
about it: `unzip -l bazel-out/.../<target>.abi.jar`.

### Strict Deps Does Not See KDoc-Only Imports

Assembling a minimal `deps` list for a new target relies on strict deps telling you what is
missing, and it has a blind spot: an `import` referenced only from a KDoc link (`[SOME_CONSTANT]`)
leaves no bytecode trace, so `jdeps` records no usage and strict deps never asks for the dep. Both
directions fail quietly. Add the dep and no message confirms it was needed; omit it and the target
still compiles, because the jar is on the transitive classpath via some other dep - until that dep
stops carrying it and the build breaks on an unresolved import, with nothing in CI having flagged
it meanwhile.

So do not trust a clean build alone when trimming deps for a freshly split target. Grep the
extracted sources for imports that appear nowhere in the code, and decide deliberately: either
declare the dep, or drop the KDoc link along with the import so no source line depends on it.

### `associates` Cascade

Test BUILD files use `associates = ["//service/src/main/kotlin:target"]` for `internal` access.
Splitting means updating each test to associate with the correct sub-target(s). A test may need
multiple associates if it accesses `internal` members from both the residual and an extracted target.

### Generated Sources

Generated source labels (KSP, SqlDelight, proto codegen) must be assigned to exactly one target.
Assigning to the wrong target causes duplicate class or missing symbol errors.

### Plugin Configuration

Only targets with `@Entity`/`@MappedSuperclass` need yawn-processor and entity-deps-processor.
Check `entities.tsv` per target -- configuring unnecessary plugins slows compilation.

Choose `noarg_cfg` from the annotations a target has, not only from its entities: the service
profiles also cover `@Path`, `@UserScopedTestable` and `@OpenForTesting` (see `_NOARG_PROFILES` in
`bazel/kotlin/kotlin_plugins.bzl`). Check with
`grep -rl '^@Path\|@UserScopedTestable\|@OpenForTesting' <src dir>`. A missing `noarg` still
compiles and fails only in integration tests, with `NoSuchMethodException: ..._$$_jvst...<init>()`.

### Detekt / testFixtures

Each extracted target needs its own detekt configuration. testFixtures may need multiple
`associates`. Check the service's Bazel macros - typically `<service>/defs.bzl`.

**This failure is silent.** Where main detekt enumerates one `-sources.jar` per target (look for an
`extra_srcjars`/sources-jar list in the module's root `src/main/kotlin/BUILD.bazel`), omitting the
new target does not error - its sources simply go unlinted, and nothing in the build tells you.
Grep that list for the sibling targets' sources jars and add the new one, plus its label wherever
the service keeps its stable target labels.

### Persistence Redistribution

When moving entities to domain targets, the central entity registration module (e.g.,
`*EntitiesModule.kt`) needs to either stay in the residual and import from all domain targets, or be
split into per-domain entity modules.

### Extension Functions

Kotlin extension functions are resolved by import, not runtime classpath. An `internal` extension
function defined in package B on a type from package A becomes invisible if A and B are split.

## Workflow

### Phase 1: Select Target and Plan

Read artifacts, identify all candidate packages, and select the lowest-risk one to extract. Prefer
the candidate with the fewest internal crossings, a reasonable file count (5-80 files), and leaf
position in the dependency graph. Do not wait for user input — pick the best candidate and proceed
directly to Phase 2.

### Phase 2: Execute One Target at a Time (bottom-up)

For each extraction:

1. Create new `BUILD.bazel` in the package directory
2. Move relevant persistence entities + queries into the domain package (if applicable)
3. Add new target as dep to residual monolith
4. Update affected test BUILD files' `associates`
5. Change `internal` to `public` where needed
6. **Verify**: `bazel build` on new target, residual, and service binary

### Extraction Order

Start with packages that have the fewest `internal` crossings (from `internal_crossings.tsv`):

- **Wave 1**: Leaf packages with 0-1 internal crossings, single consumer (usually a root Module)
- **Wave 2**: Small-medium domain packages, absorbing persistence entities from a central package
- **Wave 3**: Large packages requiring sub-splitting (split by subdirectory, following test BUILD
  structure)
- **Wave 4**: Hub/root stays as residual (app entrypoint, wiring modules, shared config, utilities)

### Verification After Every Split

```bash
bazel build //service/src/main/kotlin:target              # residual compiles
bazel build //service/src/main/kotlin/.../pkg:new_target   # new target compiles
bazel build //service/src/main/kotlin:service_bin           # binary links
bazel test //service/src/test/kotlin/.../pkg/...            # tests pass
```

If you changed plugin config on the residual (for example removed `noarg_cfg`), also run the
residual's integration and component tests, not only the extracted package's tests.

Building is not enough - it proves nothing about whether the split achieved anything. Also confirm
the dependency actually moved, and that every remaining edge is one something genuinely uses:

```bash
# Who still reaches the extracted target? Each hit must be a real consumer, not wiring or a re-export.
bazel query "rdeps(//service/..., //service/src/main/kotlin/.../pkg:new_target, 1)"
# The residual should no longer reach it unless its own sources reference it.
bazel query "deps(//service/src/main/kotlin:target)" | grep new_target
# And the test that motivated the split should now name far fewer first-party targets.
bazel query "deps(//service/src/test/kotlin/.../pkg:some_unit_test)" | grep -c "^//service"
```

## Agent Usage

**One domain per agent invocation.** Not "split everything."

### Core Principles

1. **Cohesion first**: Group code by domain, not by layer. Entities belong with their domain code.
2. **Classify boundary crossings, don't fear them**: Use the classification rubric above for each
   import that crosses the proposed boundary.
3. **Import count != coupling strength**: Look at WHAT is imported, not HOW MANY.
