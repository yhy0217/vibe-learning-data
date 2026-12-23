# SDUI Factory Paths

**Do not use this file as the source of truth for function signatures.** Factory signatures
change as new parameters are added, old ones are deprecated, and helper types evolve. Instead,
read the actual factory source file before generating any call site.

This file tells you **where to find** the relevant factory and **what to look for** in it.

---

## How to use this guide

For each factory you need to call:

1. **Open the source file** listed below
2. **Read the public entry-point method(s)** — note every parameter name, type, and default
3. **Read any nested spec or data classes** defined alongside the entry-point method — their names
   and fields vary by factory and must be read from source; they change independently of the method
   signature and are the second most common source of drift
4. **Generate your call using the live signature**, not from memory or this doc

---

## Core element factories

> All paths below are relative to
> `core/core-layout/src/main/kotlin/com/faire/layout/server_driven_ui_converters/utils/`

**Prepend `core/core-layout/src/main/kotlin/com/faire/layout/server_driven_ui_converters/utils/` to every filename below before opening the file.**

| What you're building            | Factory file to read                                                                                                   |
| ------------------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| Text (`SDUIText`)               | `SDUITextFactory.kt`                                                                                                   |
| Image (`SDUIImage`)             | `SDUIImageFactory.kt`                                                                                                  |
| Button (`SDUIButton`)           | `SDUIButtonFactory.kt`                                                                                                 |
| Icon (`SDUIIcon`)               | `SDUIIconFactory.kt`                                                                                                   |
| Avatar (`SDUIAvatar`)           | `SDUIAvatarFactory.kt`                                                                                                 |
| Icon button (`SDUIIconButton`)  | `SDUIIconButtonFactory.kt`                                                                                             |
| Component wrapper (`Component`) | `SDUIComponentContainerFactory.kt` — read `createContainer`, `ComponentLoggingSpec`, and `ComponentContainerStyleSpec` |

---

## Component factories

> All paths below are relative to
> `core/core-layout/src/main/kotlin/com/faire/layout/server_driven_ui_converters/utils/`

**Prepend `core/core-layout/src/main/kotlin/com/faire/layout/server_driven_ui_converters/utils/` to every filename below before opening the file.**

| Component        | Factory file to read                 |
| ---------------- | ------------------------------------ |
| Alert banner     | `SDUIAlertBannerComponentFactory.kt` |
| Banner           | `SDUIBannerComponentFactory.kt`      |
| Header           | `SDUIHeaderComponentFactory.kt`      |
| Carousel         | `SDUICarouselComponentFactory.kt`    |
| Spacer           | `SDUISpacerComponentFactory.kt`      |
| Divider          | `SDUIDividerComponentFactory.kt`     |
| Tile wrapper     | `SDUITileWrapperComponentFactory.kt` |
| Tile container   | `SDUITileContainerFactory.kt`        |
| Brand tile       | `SDUIBrandTileFactory.kt`            |
| Product tile     | `SDUIProductTileFactory.kt`          |
| Button component | `SDUIButtonComponentFactory.kt`      |

Building a horizontal line / visual separator? Use `SDUIDividerComponentFactory` /
`DividerComponent`, not `SDUISpacerComponentFactory`'s `SpacerVariant.HORIZONTAL_LINE` — that
variant (and `SpacerComponent.style` generally) is deprecated proto-side.

For component-specific factories not in the shared utils package, search near the producer
or fetcher file for that surface:

```bash
find layout/src/main/kotlin/com/faire/<surface>/ -name "*Factory.kt"
```

---

## What to look for when reading a factory

### Entry-point method

Look for the public `fun build*` or `fun create*` method. Note:

- Every parameter name and its type (especially sealed classes and nested specs)
- Which parameters have defaults (safe to omit in most call sites)
- Whether parameters are `required` vs `optional` in practice (check nearby callers if unclear)

### Nested spec / data classes

Most component factories define helper types as inner classes or companion objects — their names
and fields vary by factory. Read these carefully; they are just as important as the top-level
method signature and change independently.

### Deprecated overloads

Factories often retain deprecated overloads alongside the current one. Use the **non-deprecated**
overload. If unsure which is current, check for the `@Deprecated` annotation.

---

## General coding conventions (stable — do not re-read from source)

These structural patterns are stable across all factories and don't require re-reading the source:

- Always use **named parameters** on all factory calls and proto constructors
- Use `private const val COMPONENT_NAME = "..."` per component type
- `SDUIComponentContainerFactory.createContainer(...)` always returns a `Component`; use
  `.copy(yourComponentField = inner)` to attach the component-specific message
- `UrlFactory` is always built lazily inside the method body (not stored as a class field)
- Use `jakarta.inject.Inject` / `jakarta.inject.Singleton` (not Guice equivalents)
