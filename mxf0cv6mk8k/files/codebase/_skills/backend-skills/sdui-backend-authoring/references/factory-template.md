# SDUI Factory Template

Use this as a **structural baseline** only. These examples illustrate class layout, DI pattern,
and code organization — not specific factory call signatures.

> Read factory source files (Step 4) before using any signature shown here — these examples are structural only. Generated output must never contain `TODO()` stubs — replace every helper body with a fully implemented call.

Examples 2 and 3 use `YOUR_COMPONENT_TYPE` and `YOUR_COMPONENT_FIELD` throughout in place of a concrete proto type — substitute the type and field name confirmed in Step 3 everywhere they appear before emitting code. The factory, component, and data-class names in Example 1 are illustrative only.

Three structural patterns are provided:

1. **Single-component `object` factory** -- no injected dependencies; use when no URL construction is needed.
2. **Multi-component `object` factory** -- same constraint; header + card list pattern.
3. **Injectable `@Singleton` class factory** -- use when the factory needs URL construction or other services.

> **TODO placeholders**: All `// TODO(YOUR_HANDLE):` comments use `YOUR_HANDLE` as a placeholder. Replace
> `YOUR_HANDLE` with the user's actual handle (collected in Step 2 of the skill workflow) before committing.

## Decision rule

| Factory needs                                        | Pattern                             |
| ---------------------------------------------------- | ----------------------------------- |
| Only data inputs (tokens, strings, counts)           | `object`                            |
| URL construction, localization, or injected services | `@Singleton internal class @Inject` |

## Sealed-class grouping for mutually exclusive parameters

Apply this pattern only when the Figma design or proto fields show two or more parameters that are
mutually exclusive or priority-ordered (e.g. fixed vs. responsive truncation). For most factories
this section does not apply — skip it if no such relationship exists in the design.

When two or more parameters represent variants of the same concept — especially when clients apply a
priority ordering between them — model them as a sealed class instead of two separate parameters:

```kotlin
sealed class TruncationSpec {
    data class Fixed(val expand: ExpandTruncationSpec) : TruncationSpec()
    data class Responsive(val expand: ResponsiveExpandTruncationSpec) : TruncationSpec()
}
```

The factory method accepts a single `truncation: TruncationSpec` parameter rather than separate
`fixedExpand` and `responsiveExpand?` parameters. Apply whenever parameters stand in a
mutual-exclusion or priority relationship on the client side.

---

## Example 1: Single-component factory

Use when the factory produces exactly one `Component`.

Read each factory source (Step 4) for its current parameters before writing the call, and map every
`TextStyleType`, `ColorTokenKey`, and `Spacing` value from the Figma frame rather than copying the
values shown here.

```kotlin
package com.faire.example.server_driven_ui_converters.utils

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUIAlertBannerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Sizing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType

private const val COMPONENT_NAME = "retailer_primary_banner"

/**
 * Factory for building the retailer primary banner SDUI component.
 */
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
object RetailerPrimaryBannerFactory {

    /**
     * Builds the retailer primary banner component for the given [query].
     *
     * @param query The search query to display in the banner
     * @param requestId The request ID for logging purposes
     */
    fun buildComponent(query: String, requestId: String?): Component {
        val titleText = SDUITextFactory.createSDUIText(
            text = query,
            textStyleType = TextStyleType.PARAGRAPH,
        )
        return SDUIAlertBannerComponentFactory.buildComponent(
            titleElement = titleText,
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = COMPONENT_NAME,
                requestId = requestId,
            ),
        )
    }
}
```

---

## Example 2: Multi-component factory

Use when the section consists of a header followed by a list of cards. Always short-circuit
to `emptyList()` when the input list is empty.

Replace `YOUR_COMPONENT_TYPE` with the proto type confirmed in Step 3, and `YOUR_COMPONENT_FIELD`
with its snake_case proto field name, before emitting code.

```kotlin
package com.faire.search_suggestions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIIconFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImageFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Radius
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.YOUR_COMPONENT_TYPE
import com.faire.proto.data.Sizing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import kotlin.reflect.jvm.jvmName

data class MissionData(
    val missionToken: String,
    val missionName: String,
    val imageUrl: String,
    val numberOfViews: Int,
)

private const val HEADER_COMPONENT_NAME = "mission_card_header"
private const val CARD_COMPONENT_NAME = "mission_refinement_card"

/**
 * Factory for building the mission card SDUI component list, consisting of a header
 * followed by one refinement card per [MissionData].
 */
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
object MissionCardComponentFactory {

    /**
     * Builds the full list of SDUI components for a mission card section.
     * Returns an empty list if [missions] is empty.
     *
     * @param missions The list of mission data to display
     * @param headerTitle The localized title text for the section header
     * @param requestId The request ID for logging purposes
     */
    fun buildComponents(
        missions: List<MissionData>,
        headerTitle: String,
        requestId: String?,
    ): List<Component> {
        if (missions.isEmpty()) return emptyList()
        return listOf(buildHeaderComponent(headerTitle, requestId)) +
            missions.map { buildRefinementCard(it, requestId) }
    }

    private fun buildHeaderComponent(headerTitle: String, requestId: String?): Component {
        val titleText = SDUITextFactory.createSDUIText(
            text = headerTitle,
            textStyleType = TextStyleType.SUBHEADING,
        )
        return SDUIHeaderComponentFactory.buildComponent(
            titleElement = titleText,
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = HEADER_COMPONENT_NAME,
                requestId = requestId,
            ),
            verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                responsiveTopSpacing = ResponsiveSpacing(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.SPACING_NONE,
                ),
            ),
        )
    }

    private fun buildRefinementCard(mission: MissionData, requestId: String?): Component {
        val inner = YOUR_COMPONENT_TYPE(
            mainText = SDUITextFactory.createSDUIText(
                text = mission.missionName,
                textStyleType = TextStyleType.PARAGRAPH,
            ),
            mainImage = SDUIImageFactory.createSDUIImage(
                url = mission.imageUrl,
                cornerRadius = Radius.RADIUS_S,
            ),
            actionIcon = SDUIIconFactory.createSDUIIcon(icon = FaireIcon(type = FaireIcon.Type.CHEVRON)),
        )
        val loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = CARD_COMPONENT_NAME,
            componentInstanceIdentifier = mission.missionToken,
            requestId = requestId,
        )
        val styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                topSpacing = Spacing.XS,
                bottomSpacing = Spacing.SPACING_NONE,
            ),
        )
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = YOUR_COMPONENT_TYPE::class.jvmName,
            loggingSpec = loggingSpec,
            styleSpec = styleSpec,
        )
        return container.copy(YOUR_COMPONENT_FIELD = inner)
    }
}
```

---

## Example 3: Injectable factory with URL-based navigation

Use when the factory needs to construct navigation URLs or use other injected services.
The class is `@Singleton` and `internal`; dependencies are injected via the constructor.

`UrlFactory` is built lazily inside the function (not stored as a field) — the standard
pattern used throughout the `layout` module.

Replace `YOUR_COMPONENT_TYPE` with the proto type confirmed in Step 3, and `YOUR_COMPONENT_FIELD`
with its snake_case proto field name, before emitting code.

```kotlin
package com.faire.search_suggestions

import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brandPage
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIHeaderComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIIconFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImageFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.proto.data.Action
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Radius
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.data.YOUR_COMPONENT_TYPE
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.jvm.jvmName

// Reuse the MissionData data class from the same package if it already exists.
private const val HEADER_COMPONENT_NAME = "mission_card_header"
private const val CARD_COMPONENT_NAME = "mission_refinement_card"

/**
 * Factory for building the mission card SDUI component list with navigation actions.
 * Uses [UrlFactory.Builder.Provider] to build brand page URLs for each card.
 */
@Singleton
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class MissionCardComponentFactory @Inject internal constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {

    /**
     * Builds the full list of SDUI components for a mission card section.
     * Returns an empty list if [missions] is empty.
     *
     * @param missions The list of mission data to display
     * @param headerTitle The localized title text for the section header
     * @param requestId The request ID for logging purposes
     */
    fun buildComponents(
        missions: List<MissionData>,
        headerTitle: String,
        requestId: String?,
    ): List<Component> {
        if (missions.isEmpty()) return emptyList()

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        return listOf(buildHeaderComponent(headerTitle, requestId)) +
            missions.map { buildRefinementCard(it, urlFactory, requestId) }
    }

    private fun buildHeaderComponent(headerTitle: String, requestId: String?): Component {
        val titleText = SDUITextFactory.createSDUIText(
            text = headerTitle,
            textStyleType = TextStyleType.SUBHEADING,
        )
        return SDUIHeaderComponentFactory.buildComponent(
            titleElement = titleText,
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = HEADER_COMPONENT_NAME,
                requestId = requestId,
            ),
            verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                responsiveTopSpacing = ResponsiveSpacing(
                    mobileAndAbove = Spacing.S,
                    tabletAndAbove = Spacing.SPACING_NONE,
                ),
            ),
        )
    }

    private fun buildRefinementCard(
        mission: MissionData,
        urlFactory: UrlFactory,
        requestId: String?,
    ): Component {
        val onClick = listOf(
            Action(
                navigate = NavigateAction(
                    link = urlFactory.brandPage(brandToken = mission.missionToken).getRelative(),
                ),
            ),
        )
        val inner = YOUR_COMPONENT_TYPE(
            mainText = SDUITextFactory.createSDUIText(
                text = mission.missionName,
                textStyleType = TextStyleType.PARAGRAPH,
            ),
            mainImage = SDUIImageFactory.createSDUIImage(
                url = mission.imageUrl,
                cornerRadius = Radius.RADIUS_S,
            ),
            actionIcon = SDUIIconFactory.createSDUIIcon(icon = FaireIcon(type = FaireIcon.Type.CHEVRON)),
        )
        val loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = CARD_COMPONENT_NAME,
            componentInstanceIdentifier = mission.missionToken,
            requestId = requestId,
        )
        val container = SDUIComponentContainerFactory.createContainer(
            componentType = YOUR_COMPONENT_TYPE::class.jvmName,
            loggingSpec = loggingSpec,
            onClick = onClick,
        )
        return container.copy(YOUR_COMPONENT_FIELD = inner)
    }
}
```
