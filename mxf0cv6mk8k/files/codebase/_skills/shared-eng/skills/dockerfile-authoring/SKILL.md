---
name: dockerfile-authoring
description: >
  Author or refactor Dockerfiles following Faire and security best practices. Use
  whenever the user asks to create, write, generate, scaffold, dockerize, containerize,
  improve, review, or refactor a Dockerfile, container image, or .dockerignore at Faire —
  even if they do not say "Dockerfile" explicitly (e.g. "containerize this app", "I need a
  Docker image for X", "make this image smaller").
metadata:
  product_area: SECURITY
  id: ad38ce02-44d6-4e6d-9cca-37d287e4a057
  version: 6
---

# Dockerfile Authoring

Create or refactor Dockerfiles at Faire.

## References (read before drafting)

1. `references/faire-conventions.md` — **overrides** everything else at Faire
2. `references/best-practices.md` — general Docker patterns where Faire rules are silent

## Before writing

Gather or infer from the repo and request: runtime, purpose (prod / CI / dev), build vs
runtime deps, entrypoint/ports, architecture, and an appropriate base image (see discovery in
references). For Node, Java, and pip-only Python, default to Faire golden images when they fit —
especially for frequent CI (backend/frontend) — see
[Golden images vs `wiz/*`](references/faire-conventions.md#golden-images-vs-wiz--tag-stability-and-ci)
in `faire-conventions.md`. Ask when an image could not be found or there is any ambiguity as to
what the best base is.

## Workflow — create

1. Read both reference files.
2. Draft the `Dockerfile` and `.dockerignore` following those references.
3. Run the self-review checklist in `faire-conventions.md`.
4. Present deliverables.

## Workflow — refactor

1. Read the existing `Dockerfile` and `.dockerignore`.
2. Read both reference files.
3. Refactor incrementally — preserve runtime behavior unless the user asked for changes.
4. Run the self-review checklist in `faire-conventions.md`.
5. Present deliverables and a brief summary of changes (security, cache/size, correctness).

## Deliverables

- Updated or new `Dockerfile`
- `.dockerignore` when the build context warrants it
- Refactor summary when applicable; note any build-time configurations that will be necessary to configure, such as secrets or build args

Use Dockerfile comments only for non-obvious choices.
