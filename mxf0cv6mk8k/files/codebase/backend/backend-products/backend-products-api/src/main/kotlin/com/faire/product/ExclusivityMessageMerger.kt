@file:TagProductArea(ProductArea.BRAND_PROMOS)

package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.FAIRE_SOURCE_BANNER
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNPAID_NOTICE
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.VOLUME_PRICING

private val LEADING_BANNER_TYPES = setOf(
    VOLUME_PRICING,
    INSIDER_UPSELL,
    INSIDER_UNDER_THRESHOLD,
    INSIDER_UNPAID_NOTICE,
    FAIRE_SOURCE_BANNER,
)

/**
 * Puts the exclusivity promo message back into an assembled promo-message list at the position assembly used to
 * emit it: after volume pricing, the insider banner and Faire Source, and before brand promos.
 *
 * Assembly builds that leading group as `listOfNotNull(volumePricing, insiderBanner, faireSource, exclusivity)`,
 * so counting the leading messages carrying one of those types reproduces the index whichever of them are absent.
 */
object ExclusivityMessageMerger {
    fun merge(
        assembly: ProductPromoMessagesAssembly,
        exclusivityPromoMessage: InformationMessage?,
    ): List<InformationMessage> {
        if (exclusivityPromoMessage == null || !assembly.exclusivitySlotOpen) return assembly.messages

        val insertionIndex = assembly.messages.takeWhile { it.type in LEADING_BANNER_TYPES }.size
        return assembly.messages.toMutableList().apply { add(insertionIndex, exclusivityPromoMessage) }
    }
}
