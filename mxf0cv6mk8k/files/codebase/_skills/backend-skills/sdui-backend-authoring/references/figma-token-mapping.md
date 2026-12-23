# Figma Token Mapping

Use this reference when analyzing a Figma design to map visual properties to the correct
Kotlin types before generating factory code.

---

## How to find token values in Figma

1. Select the layer (text, shape, or image) in the Figma frame
2. Open **Dev Mode** (top-right toggle) or the **Inspect panel** on the right sidebar
3. Under **Fill**, **Typography**, or **CSS**: look for variables prefixed with `--slate-color-*` or `--color-*`
4. If the value shows only a raw hex (no variable name), the layer may not be using the design system tokens — stop and ask: "The [layer name] layer uses a raw color value (#XXXXXX) rather than a design token. Please confirm which `ColorTokenKey` this maps to, or ask your designer to apply the correct token in Figma before we proceed."

---

## Text color mapping

| Figma CSS variable                  | `ColorTokenKey`       |
| ----------------------------------- | --------------------- |
| `--slate-color-text-default`        | `CORE_TEXT_PRIMARY`   |
| `--color-text-default`              | `CORE_TEXT_PRIMARY`   |
| `--slate-color-text-subdued`        | `CORE_TEXT_SECONDARY` |
| `--color-text-subdued`              | `CORE_TEXT_SECONDARY` |
| `--slate-color-action-default`      | `ACTION_TEXT_DEFAULT` |
| `--color-action-default`            | `ACTION_TEXT_DEFAULT` |
| `--slate-color-action-icon-default` | `ACTION_ICON_DEFAULT` |
| `--slate-color-action-icon-subdued` | `ACTION_ICON_SUBDUED` |

**If the token name is not in this table**, stop and ask the user which `ColorTokenKey` to use.
Do not guess. Colors are easy to miss.

---

## Background and surface color mapping

| Figma CSS variable                  | `ColorTokenKey`            |
| ----------------------------------- | -------------------------- |
| `--slate-color-background-default`  | `CORE_BACKGROUND_PRIMARY`  |
| `--slate-color-surface-raised`      | `CORE_BACKGROUND_TERTIARY` |
| `--slate-color-surface-overlay`     | `CORE_SURFACE_ENABLED`     |
| `--slate-color-decorative-tint-10`  | `DECORATIVE_TINT_10`       |
| `--slate-color-decorative-tint-30`  | `DECORATIVE_TINT_30`       |
| `--slate-color-decorative-shade-30` | `DECORATIVE_SHADE_30`      |
| `--slate-color-decorative-shade-60` | `DECORATIVE_SHADE_60`      |

These appear in `backgroundColor` or `backgroundColorSpec` on component and container factories.

---

## Border and feedback color mapping

| Figma CSS variable               | `ColorTokenKey`        |
| -------------------------------- | ---------------------- |
| `--slate-color-border-default`   | `CORE_BORDER_PRIMARY`  |
| `--slate-color-border-subdued`   | `CORE_BORDER_PRIMARY`  |
| `--slate-color-feedback-warning` | `CORE_BORDER_WARNING`  |
| `--slate-color-feedback-error`   | `CORE_BORDER_CRITICAL` |
| `--slate-color-feedback-success` | `CORE_BORDER_SUCCESS`  |

---

## Text style mapping

| Figma font size / weight | `TextStyleType`   | `TextDecorator` |
| ------------------------ | ----------------- | --------------- |
| 10–12px Regular          | `LABEL`           | none            |
| 12px Medium              | `LABEL`           | `EMPHASIS`      |
| 14px Regular             | `PARAGRAPH`       | none            |
| 14px Medium              | `PARAGRAPH`       | `EMPHASIS`      |
| 16px Regular             | `SUBHEADING`      | none            |
| 16px Medium              | `SUBHEADING`      | `EMPHASIS`      |
| 20px (Regular/Medium)    | `SECTION_HEADER`  | none            |
| 24px (Regular/Medium)    | `PAGE_HEADER`     | none            |
| 28–32px Sans             | `DISPLAY_S_SANS`  | none            |
| 28–32px Serif            | `DISPLAY_S_SERIF` | none            |
| 36–40px                  | `DISPLAY_M`       | none            |
| 44–48px                  | `DISPLAY_L`       | none            |
| 56px+                    | `DISPLAY_XL`      | none            |

When in doubt about font size mapping, check the `TextStyleType` proto enum in
`protos/src/main/proto/indigofair/slate_*.proto` and ask the user which value maps to their design.

---

## Text justification mapping

| Figma text alignment   | `TextJustification`        |
| ---------------------- | -------------------------- |
| Left / Start (default) | `TextJustification.START`  |
| Center                 | `TextJustification.CENTER` |
| Right / End            | `TextJustification.END`    |

Only set `textJustification` explicitly when the design shows center or right alignment.
Omit the parameter (defaults to `START`) for left-aligned text.

---

## Vertical spacing mapping

### Use `SimpleSpacing` when

- The same spacing applies to all breakpoints
- No Figma responsive annotation is present

```kotlin
SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
    topSpacing = Spacing.XS,
    bottomSpacing = Spacing.SPACING_NONE,
)
```

### Use `ResponsiveSpacing` when

- The design specifies different values for mobile vs. tablet
- A responsive annotation is present in the Figma frame

```kotlin
SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
    responsiveTopSpacing = ResponsiveSpacing(
        mobileAndAbove = Spacing.S,
        tabletAndAbove = Spacing.SPACING_NONE,
    ),
)
```

**When to ask the user:** If the Figma design does not clearly specify responsive breakpoints,
ask the user before choosing `ResponsiveSpacing`. The wrong choice is a non-obvious bug.

### Common `Spacing` enum values

| Token          | Approximate px |
| -------------- | -------------- |
| `SPACING_NONE` | 0              |
| `XXXS`         | 2              |
| `XXS`          | 4              |
| `XS`           | 8              |
| `S`            | 12             |
| `R`            | 16             |
| `L`            | 24             |
| `XL`           | 32             |
| `XXL`          | 48             |
| `XXXL`         | 72             |

---

## Horizontal spacing mapping

Use `HorizontalSpacing.SimpleSpacing` for left/right padding. Only set this when the design
explicitly shows horizontal insets on the component container.

```kotlin
SDUIComponentContainerFactory.ComponentContainerStyleSpec(
    horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(
        leadingSpacing = Spacing.R,
        trailingSpacing = Spacing.R,
    ),
)
```

If horizontal spacing is not annotated in the Figma frame, omit it (defaults to no padding).

---

## Image properties

| Figma property        | Kotlin field                                                                  |
| --------------------- | ----------------------------------------------------------------------------- |
| Corner radius small   | `cornerRadius = Radius.RADIUS_S`                                              |
| Corner radius medium  | `cornerRadius = Radius.RADIUS_M`                                              |
| Fully rounded/pill    | `cornerRadius = Radius.RADIUS_PILL`                                           |
| Responsive image size | `responsiveImageSize = ResponsiveInt(mobileAndAbove = N, tabletAndAbove = M)` |

---

## Pre-finalize checklist

Before writing code, verify that you have mapped the following for **every** visual element:

- [ ] Text color (`ColorTokenKey` or explicitly `null` for default primary)
- [ ] Text style (`TextStyleType` + any `TextDecorator`)
- [ ] Text justification (`TextJustification`) — only set if non-default (center or right)
- [ ] Background or surface color (if the component has a card/banner background)
- [ ] Image corner radius and responsive size (if applicable)
- [ ] Icon type and size
- [ ] Vertical spacing — simple or responsive?
- [ ] Horizontal spacing — only if explicitly shown in the design
- [ ] Analytics strings (`componentName`, `componentInstanceIdentifier`)
- [ ] Localization TODOs on user-facing strings
- [ ] Click/view actions — will they require URL construction? (if yes, use injectable class pattern)

If any item is unclear, stop and ask the user before generating code.
