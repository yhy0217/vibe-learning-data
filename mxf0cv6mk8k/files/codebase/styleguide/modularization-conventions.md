# Faire Backend Project Guidelines

The following guidelines and conventions exist so that our modularization efforts follow a common vision.

For a more dense, but fulsome description, see: [Reference: Backend project
architecture](https://docs.google.com/document/d/1htV4jpESdGkXbK4VqzgGRr1wphH-GZI-J7eTI6hUudk/edit?tab=t.0#heading=h.nc1esvgbgykg).

## What should be a project?

A project is an independent area of code that does not need to expose its implementation
details to other projects. It may be its own service (such as the messenger or
experiments services) or a feature area within a service (such as taxonomy, category
trees, and brand CRMs).

## Naming conventions

- Sub-projects should use the top-level project name as a prefix.
  - For example, sub-projects of `//backend` should be prefixed with "backend", like `backend-search`.
  - This keeps project names unique across the repo.
- If the interfaces must be split from the implementation for a project, the interfaces
  should be in a subproject named `<projectname>-api`.
  - For example: `//backend/backend-search/backend-search-api` contains backend search interfaces.
  - This split should be done when required to avoid cyclic dependencies.
  - What we consider interfaces are any publicly facing data classes, interfaces, abstract classes, etc.
  - Jobs might be in the API project, for example, so they could be published from other projects.
- Testing code specific to the project, such as service fakes, reusable test scenarios,
  and user tester extensions (i.e. endpoint proxies for tests), should be in the
  `testFixtures` source set. Never put fakes in a production module's `src/main`.
- Setting declarations and FSL configurations should be in the `<projectname>-settings` package.
  - For example: `//backend/backend-search/backend-search-settings` contains settings used
    primarily in `backend-search`.
  - FSL configurations should be in the `settingsValues` source set of the same package
    in which the settings are declared.

## Organization

- Each separately running service should have its own base project at the root of the backend repository.
  - For example: `//backend`, `//experiments`, or `//shop-integration`.
- Independent code that could be reused across multiple services should be in `//core`.
  - Integrations with external vendors should be in a subproject of `//core` such as `//core/vendor/mailchimp`
    - Fakes for those integrations go in the vendor project's `testFixtures` too. A fake that a
      dev or sandbox server installs at runtime can't depend on `testonly` code, so only that
      kind goes in a `-fake` subproject, such as `//core/vendor/mailchimp/mailchimp-fake`.
  - Code to provide test utilities that can be reused for multiple services should be in
    `//core/core-test-infrastructure`
- Utility code for Misk should be added to `//misk-core`
- Keep reusable `//core` projects free of web-framework types (Misk, Jersey `javax.ws.rs` /
  `com.sun.jersey`). Put each reusable framework adapter (Misk interceptor or module, Jersey
  filter) in a sibling target such as `<project>-misk` (or in the owning service if it will not
  be reused across services), and have the framework-neutral base accept plain Kotlin types.
- When a `*Queries` object is needed across projects `persistence` should be a last
  resort. Instead consider moving the `*Queries` object to an `-api` project, or
  breaking up the object

## Dependencies

For how dependencies are declared on Bazel targets (`deps`, `exports`, `associates`, and
`testonly` test fixtures), see [bazel.md](bazel.md).

### Within `backend`

The rules below use `//backend` as an example, but these rules hold true for dependencies
within any service.

- Implementation projects should not depend on each other to avoid circular dependencies,
  e.g. `//backend/backend-X` projects should not depend on `//backend/backend-Y` and vice
  versa. One exception is `//backend/backend-common` which can be depended on by other
  `//backend/backend-X` projects but cannot depend on them.
- Similarly, API projects should not depend on each other to avoid circular dependencies,
  e.g. `//backend/backend-X/backend-X-api` projects should not depend on
  `//backend/backend-Y/backend-Y-api` and vice versa.
- Implementation projects can depend on other API projects, e.g. `//backend/backend-X`
  projects can depend on `//backend/backend-Y/backend-Y-api`, and `//backend/backend-Y`
  can depend on `//backend/backend-X/backend-X-api`.
- Settings projects can depend on API projects, e.g. `//backend/backend-X/backend-X-settings`
  projects can depend on `//backend/backend-X/backend-X-api` and
  `//backend/backend-Y/backend-Y-api`.
- API projects should not depend on settings projects, e.g.
  `//backend/backend-X/backend-X-api` projects should not depend on
  `//backend/backend-X/backend-X-settings`.
- Settings projects should not depend on other settings projects to avoid circular
  dependencies, e.g. `//backend/backend-X/backend-X-settings` projects should not depend
  on `//backend/backend-Y/backend-Y-settings` and vice versa.
- Test fixtures (`src/testFixtures`) are `testonly` targets, so only test and other test
  fixture targets can depend on them.
- Service `src/main` targets should not depend on `settingsValues` targets directly. See
  Rules 7.5 and 7.6 in [bazel.md](bazel.md).

The Bazel dependency linter (`tools/dependency_linter`) enforces the API-to-API rule and the
cross-service rules below for the services enrolled in it. Some existing violators are
configured as exclusions in `tools/dependency_linter/config.bzl`.

### Within `core`

Historically, we've used `//core` as a building block for other services such that
`//core/core-X` can be depended on by `//backend` and `//search`, for example. We also
failed to prevent `//core/core-X` and `//core/core-Y` packages that depended on each
other directly, leading to a proliferation of circular dependency risks. Many small
`//core/core-X` packages exist that are used by other `//core/core-Y` packages, such as
`//core/core-ids`, `//core/core-extensions`, `//core/core-http`, etc.

For new code, we should use `-api` packages to organize code within `//core` the same as
we would with any other services. Public classes that will be used outside of
`//core/core-X` should be in `//core/core-X-api`, and `//core/core-X` should contain only
implementations that are internal to `//core/core-X`.

### Between `backend` and other services

The rules below use `//backend` and `//search` as examples, but these rules hold true for
dependencies between any 2 services.

- Different service implementations should not depend on each other, e.g. `//backend`
  should not depend on `//search` and vice versa.
- During the migration period when a new service is being split out from `//backend`,
  there may be a project such as `//inference/inference-migrating` that is used for sharing
  common code during service extraction and is therefore a temporary exception to the
  rule.
- `//backend` can only depend on `//search/search-client`, the project that exposes the
  search API.
- `//search/search-client` should only contain the interface search service exposes to
  other services. Shared objects, data classes, enums, settings, and other shared code
  should go into a `//core/core-*` package that both `//backend` and `//search` depend on.
- Events that are used to communicate between services must live in the publishing
  services `//$service/$service-client/$service-client-events` project. **Do not add to
  `//events` legacy project.**
  - For events that are not yet moved out of monolith, they should be in a project like
    `//events/events-$service`. Any new events should know the service that will
    eventually publish them.
- Other shared dependencies between services should live in `//core`. `//core` should not
  depend on anything else besides subprojects of `//core` and `//protos`.
- When a shared `//core` class exposes a per-service seam (typically a nested
  `interface DataLoader`), only **data access** belongs in the service-side implementation.
  Precedence chains, defaulting, tie-breaks, expiry/eligibility predicates, and feature-flag reads
  belong in a pure resolver in `//core/core-X`, over a fact type in `//core/core-X-api` — otherwise
  every service re-implements them and the implementations drift. See the
  [shared DataLoader playbook](../.agents/skills/service-extraction/references/shared-dataloaders.md).

## Internals

- Only code meant to be used by other projects should be public.
- Use the `internal` keyword for public within the project.

## Creating a new project

Use `./scripts/new_project.py` to scaffold Bazel source directories and minimal `BUILD.bazel`
files. Top-level paths create a **service** (no `-api` by default; registered in
`.managed.bazelproject`). Nested paths create a **project** under an existing service
(sibling `-api` by default). Use `--only_settings` for settings modules, and
`--with_api` / `--no_api` to override the default. New projects are Bazel-only; see
`styleguide/bazel.md` for BUILD conventions.

## Questions?

The `#backend-bazel` Slack channel is the best place to reach other backend engineers
who have worked on modularization.
