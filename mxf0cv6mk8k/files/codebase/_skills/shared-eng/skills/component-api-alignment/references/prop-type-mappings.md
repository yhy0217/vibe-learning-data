# Prop Type Mapping Vocabulary

This reference documents how Figma component property types map to platform-specific types in the Slate API alignment process. Derived from existing entries in the Slate Component Props database.

---

## Figma → Platform Type Mappings

| Figma Type      | Web Type    | iOS Type       | Android Type   | Notes                                                            |
| --------------- | ----------- | -------------- | -------------- | ---------------------------------------------------------------- |
| Boolean         | `bool`      | `bool`         | `bool`         | Optional modifier common; add `optional` if not always required  |
| Enum / Variant  | `enum`      | `enum`         | `enum`         | Complex variants with nested props may map to `object` on mobile |
| String          | `string`    | `string`       | `string`       | Add `optional` if the prop is nullable                           |
| Nested Instance | `component` | `view builder` | `view builder` | Figma name uses `→` prefix (e.g., `→ Icon Instance`)             |
| Slot            | `component` | `view builder` | `view builder` | Used for content injection / composition slots                   |
| Int             | `int`       | `int`          | `int`          | Integer values                                                   |
| Float           | `float`     | `float`        | `float`        | Decimal/range values (e.g., progress [0, 1])                     |
| N/A             | —           | —              | —              | Platform-specific: set Platform to `["Figma"]`                   |

---

## Web Type Vocabulary

Valid values for `Web Type` (multi_select):

- `bool` — boolean
- `enum` — enumeration / union type
- `string` — text string
- `component` — React component / slot
- `int` — integer number
- `float` — floating-point number
- `object` — plain object / record type
- `nested props` — props that belong to a variant-specific namespace
- `optional` — add alongside another type to indicate the prop is not required
- `N/A` — not applicable for this platform

---

## iOS Type Vocabulary

Valid values for `iOS Type` (multi_select):

- `bool` — boolean
- `enum` — SwiftUI enum type
- `string` — String
- `view builder` — SwiftUI ViewBuilder / @ViewBuilder
- `int` — Int
- `float` — Double or CGFloat
- `object` — struct or class
- `nested prop` — dot-notation subprop (e.g., `success.showIcon`)
- `optional` — add alongside another type for Optional<T>
- `N/A` — not applicable for this platform

---

## Android Type Vocabulary

Valid values for `Android Type` (multi_select):

- `bool` — Boolean / Kotlin Boolean
- `enum` — Kotlin enum class or sealed class
- `string` — String
- `view builder` — Composable lambda / @Composable
- `int` — Int
- `float` — Float
- `object` — data class
- `nested prop` — dot-notation subprop
- `optional` — add alongside another type for nullable type
- `N/A` — not applicable for this platform

---

## Naming Conventions

### Figma → Web

- Convert to camelCase: `Show Icon` → `showIcon`, `Accessibility Label` → `accessibilityLabel`
- Nested instance props use the slot name: `→ Icon Instance` → `icon` or `Icon`
- Boolean props that toggle visibility: `Show Label` → `showLabel`

### Figma → iOS

- camelCase same as Web for most props
- Nested/variant-specific props use dot notation: `Show Icon→ Variant: Success` → `success.showIcon`
- Accessibility props often use native equivalents: `Accessibility Label` → use system `accessibilityLabel`

### Figma → Android

- camelCase same as Web/iOS
- Accessibility: `Accessibility Label` → `contentDescription`
- Nested/variant props use dot notation same as iOS

---

## Platform Scoping Patterns

### Figma-only props

Mark `Platform: ["Figma"]` when:

- The prop controls internal Figma layout (e.g., `Open`, `Has Prefix`, `Show Border`)
- The behavior is handled programmatically in code (e.g., state managed internally)
- Add a `Notes` value explaining the code equivalent (e.g., "web: controlled internally")

### Figma + Web only

Mark `Platform: ["Figma", "Web"]` when:

- The feature isn't yet implemented on mobile platforms
- Nested instance props not applicable to mobile (e.g., icon slot that mobile doesn't support)

### All platforms

Mark `Platform: ["All"]` when:

- The prop exists and works identically across Web, iOS, and Android
- This is the default assumption for most semantic props (variant, size, isDisabled, etc.)

---

## Worked Examples

### Boolean → All platforms

```
Figma Name: isDisabled
Figma Type: Boolean
Web name: disabled       Web Type: [bool, optional]
iOS name: isDisabled       iOS Type: [bool, optional]
Android name: isDisabled   Android Type: [bool, optional]
Platform: All
```

### Enum / Variant → All platforms

```
Figma Name: Variant
Figma Type: Enum
Web name: variant          Web Type: [enum]
iOS name: variant          iOS Type: [enum]
Android name: variant      Android Type: [enum]
Platform: All
```

### Nested Instance → Figma + Web

```
Figma Name: → Icon Instance
Figma Type: Nested Instance
Web name: Icon             Web Type: [component]
iOS name: (blank)          iOS Type: (blank)
Android name: (blank)      Android Type: (blank)
Platform: ["Figma", "Web"]
```

### Float → All platforms

```
Figma Name: Progress
Figma Type: Enum (uses enum in Figma but maps to float in code)
Web name: progress         Web Type: [float]
iOS name: progress         iOS Type: [float]
Android name: progress     Android Type: [float]
Platform: All
Notes: Range [0, 1] for code
```

### Boolean → Figma-only (internal toggle)

```
Figma Name: Open
Figma Type: Boolean
Platform: ["Figma"]
Notes: web: controlled internally
```

### Nested variant-specific Boolean

```
Figma Name: Show Icon→ Variant: Success
Figma Type: Boolean
Web name: showIcon              Web Type: [bool, optional]
iOS name: Success.showIcon      iOS Type: [nested prop, optional]
Android name: Success.showIcon  Android Type: [nested prop, optional]
Platform: All
Notes: Can optionally be shown when Success variant is 100% - defaults to true
```
