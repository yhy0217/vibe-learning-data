package com.faire.layout_compiler.page_template

import com.faire.layout.ResponsiveValue
import com.faire.proto.data.Component
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import com.faire.proto.data.WebClientSize.DESKTOP
import com.faire.proto.data.WebClientSize.MOBILE
import com.faire.proto.data.WebClientSize.TABLET
import com.faire.proto.data.WebClientSize.XLARGE_DESKTOP

private val VIEWPORTS = listOf(MOBILE, TABLET, DESKTOP, XLARGE_DESKTOP)

internal fun viewports(): List<WebClientSize> = VIEWPORTS

/**
 * Merges group-major: for each component group in declaration order, folds every viewport's
 * consumed components for that group into the canonical list before moving on to the next group. A
 * viewport-major merge (folding each viewport's whole multi-group sequence in turn) would let a
 * narrower viewport's next-group items claim an earlier canonical position than a wider viewport's
 * still-unconsumed same-group items, reordering groups relative to each other.
 */
internal fun buildCanonicalComponents(
    componentsByGroup: List<Map<WebClientSize, List<ConsumedComponent>>>,
): List<ConsumedComponent> =
    componentsByGroup.flatMap { byViewport ->
        // Viewports skip components gated to other viewports, so their lists are interleaved subsequences of the
        // source rather than prefixes of it; taking the consumed components in source order keeps each in its place.
        VIEWPORTS.flatMap { byViewport[it].orEmpty() }.distinctBy { it.slot }.inSourceOrder()
    }.distinctBy { it.slot }

internal fun buildCanonicalComponentsFromPairs(
    itemsByGroup: List<Map<WebClientSize, List<Pair<ConsumedComponent, Float>>>>,
): List<ConsumedComponent> = buildCanonicalComponents(
    componentsByGroup = itemsByGroup.map { byViewport -> byViewport.mapValues { (_, items) -> items.map { it.first } } },
)

private fun List<ConsumedComponent>.inSourceOrder(): List<ConsumedComponent> {
    val bySource = groupBy { it.slot.source }.mapValues { (_, items) -> items.sortedBy { it.slot.offset }.iterator() }
    return map { bySource.getValue(it.slot.source).next() }
}

/**
 * Concatenates each viewport's own consumed items back into a single per-viewport sequence, in
 * component-group declaration order.
 */
internal fun <T> flattenByViewport(
    itemsByGroup: List<Map<WebClientSize, List<T>>>,
): Map<WebClientSize, List<T>> =
    VIEWPORTS.associateWith { viewport -> itemsByGroup.flatMap { it[viewport].orEmpty() } }

internal fun ResponsiveValue<Spacing>.toResponsiveSpacing(): ResponsiveSpacing = ResponsiveSpacing(
    mobileAndAbove = mobileAndAbove,
    tabletAndAbove = tabletAndAbove,
    desktopAndAbove = desktopAndAbove,
)

/**
 * Marks the first [numRequired] components as [Component.isRequiredForInteractivity] = true,
 * ensuring at least [numRequired] components are marked across all viewports. A component counts
 * toward the quota only if it appears in [viewportComponents] for that viewport.
 *
 * When [numRequired] is null, components are returned unchanged.
 */
internal fun markComponentsWithRequiredForInteractivity(
    components: List<ConsumedComponent>,
    viewportComponents: Map<WebClientSize, List<ConsumedComponent>>,
    numRequired: Int?,
): List<ConsumedComponent> {
    if (numRequired == null) return components
    val slotsByViewport = viewportComponents.mapValues { (_, consumed) -> consumed.mapTo(HashSet()) { it.slot } }
    val countSoFar = VIEWPORTS.associateWith { 0 }.toMutableMap()
    return components.map { consumed ->
        val applicableViewports = VIEWPORTS.filter { viewport ->
            slotsByViewport[viewport]?.contains(consumed.slot) != false
        }
        val shouldMark = applicableViewports.any { viewport ->
            countSoFar.getValue(viewport) < numRequired
        }
        if (shouldMark) {
            for (viewport in applicableViewports) {
                countSoFar[viewport] = countSoFar.getValue(viewport) + 1
            }
            consumed.copy(component = consumed.component.copy(isRequiredForInteractivity = true))
        } else {
            consumed
        }
    }
}
