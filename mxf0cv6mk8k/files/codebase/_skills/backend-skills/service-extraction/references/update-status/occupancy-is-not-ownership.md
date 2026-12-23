# Occupancy is not ownership

Read this before changing `backend/SERVICE_EXTRACTION.md`. These rules
apply only when `service-root` is `backend`.

Typical extraction docs track features moving into a new service. Nested
`backend/` is the opposite: it already holds a lot of non-orders code
that has to leave. A `backend-*` directory is not proof that Orders
owns that code.

## Do not

- Add a **What Lives in the Service Today** bullet just because a
  `backend-*` module exists.
- Fill `features` or `service-infrastructure` from every module under
  `backend/`.
- Copy leftover modules into `SERVICE_BOUNDARY.md`.
- Claim leftover code as Orders-owned.
- Rewrite
  `backend/references/backend-package-destinations.md`. That table is
  the leftover package map; it is not auto-generated.

`features` and `service-infrastructure` markers are optional here. If
they are missing, skip those sections, as with any other service.

## Features markers

Read sibling `SERVICE_BOUNDARY.md` **What Lives Here** and **What Does
Not Live Here** before listing modules.

When updating `features`:

- Keep a bullet only if its bolded name is in **What Lives Here**, or
  it is already in the section and is not under **What Does Not Live
  Here**.
- For kept bullets, update only `_Modules in the service:_`, and only
  with modules that belong to that Orders-owned item.
- Remove a bullet if its name is under **What Does Not Live Here**.
- Do not add a new bullet from a leftover module name.
- In `WARNINGS`, report how many leftover modules were skipped. Do not
  list them.

## Service-infrastructure markers

Leave host modules that are already listed (`backend-monolith`,
`backend-webserver`, `backend-client`, and similar). Do not add leftover
product modules as infrastructure.

## Warnings

If leftover modules were skipped, add one `WARNINGS` line with the
count, for example:

`skipped 120 leftover modules; did not add them as features`

Do not list the module names.
