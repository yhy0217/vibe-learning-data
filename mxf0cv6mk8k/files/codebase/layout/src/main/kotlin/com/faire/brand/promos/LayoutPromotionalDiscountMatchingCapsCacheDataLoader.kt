package com.faire.brand.promos

import com.faire.promotional_events.PromotionalDiscountMatchingCapsProvider
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPromotionalDiscountMatchingCapsCacheDataLoader @Inject constructor() :
    PromotionalDiscountMatchingCapsProvider.DataLoader {
    override fun loadPromotionalDiscountMatchingCapsByPromotionalEventType(
        promotionalEventType: PromotionalEventType,
    ): List<PromotionalDiscountMatchingCap> {
        // Layout has no replica of promotional_discount_matching_caps, so the provider always falls back to
        // DefaultDiscountMatchingCapResolver. This matches the flat settings layout read before. Only revisit (INS2-576)
        // if a non-default cap row is added that layout must honour.
        return listOf()
    }
}
