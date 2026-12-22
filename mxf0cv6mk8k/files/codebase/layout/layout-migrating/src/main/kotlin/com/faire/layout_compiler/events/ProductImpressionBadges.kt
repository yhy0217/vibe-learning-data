package com.faire.layout_compiler.events

import com.faire.proto.badges.Badge
import com.faire.proto.data.BadgesForProductImpressions

/**
 * The badge data a product impression records that a renderable product tile's wire shape drops.
 *
 * @property badges The product tile's badges (e.g. Bestseller), including those not displayed to the user.
 *           Each one is recorded as a `BadgeImpression` row.
 * @property brandBadges The insider benefits of the tile's brand shown under the brand name (e.g. free shipping,
 *           opening order discount). Serialized into the product impression's `badgesJson`.
 */
data class ProductImpressionBadges(
    val badges: List<Badge>,
    val brandBadges: BadgesForProductImpressions,
)
