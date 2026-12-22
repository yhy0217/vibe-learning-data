package com.faire.layout.category_page

import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Placement.BELOW_BREADCRUMB
import com.faire.proto.data.LayoutElement.Placement.BELOW_TITLE
import com.faire.proto.data.LayoutElement.Placement.TOP
import com.faire.proto.data.LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL

private val FULL_WIDTH_PLACEMENT_TYPES = setOf(
    MULTI_IMAGE_TITLE_BANNER,
    SMALL_MAKER_TILE_CAROUSEL,
    PRODUCT_TILE_CAROUSEL,
)

private val TOP_PLACEMENTS = setOf(BELOW_TITLE, BELOW_BREADCRUMB, ABOVE_TITLE, TOP)

/**
 * TODO(runce.zhang): TEMPORARY — remove ~2026-06-26 (a couple of days after rollout, see PR #273193).
 *
 * The BELOW_BREADCRUMB placement for these full-width types is now set at generation time in each
 * category-page recommender's `recommend()`. But category-page layouts are pre-generated offline by
 * `GlobalLayoutCalculatorTask` and only refreshed ~nightly, so already-stored content still carries
 * the old top placement until it regenerates. This serve-time override — previously done by
 * `CategoryPageLayoutAdjuster.maybeReplaceLayoutPlacement` — keeps the placement correct during that
 * window. Once regeneration has propagated everywhere, delete this file and its call sites.
 */
internal fun LayoutElement.withFullWidthPlacementForPregeneratedContent(): LayoutElement =
    if (type in FULL_WIDTH_PLACEMENT_TYPES && placement in TOP_PLACEMENTS) {
        copy(placement = BELOW_BREADCRUMB)
    } else {
        this
    }
