package com.faire.layout.proximity_insight

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proximity_insight.ProximityInsightBrandStatus
import com.faire.proximity_insight.ProximityInsightBrandStatusLoader
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class LayoutProximityInsightBrandStatusLoader @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : ProximityInsightBrandStatusLoader {
    override fun loadBrandStatus(brandToken: Token<BRAND>): ProximityInsightBrandStatus? {
        val brand = layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken))[brandToken] ?: return null

        return ProximityInsightBrandStatus(
            active = brand.active == true,
            isInternal = brand.isInternal == true,
            vacationStartDate = brand.vacationStartDate,
            vacationEndDate = brand.vacationEndDate,
        )
    }
}
