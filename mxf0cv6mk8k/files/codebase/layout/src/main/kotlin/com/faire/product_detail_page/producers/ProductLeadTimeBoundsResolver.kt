package com.faire.product_detail_page.producers

import com.faire.proto.data.Brand
import com.faire.proto.data.ProductLeadTimeConfig

internal object ProductLeadTimeBoundsResolver {
    fun resolveEffectiveLeadTime(
        brand: Brand,
        productLeadTimeConfig: ProductLeadTimeConfig?,
    ): EffectiveLeadTime {
        return resolveEffectiveLeadTime(
            brandLowerBoundLeadTimeDays = brand.lowerBoundLeadTimeDays,
            brandUpperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
            brandLeadTimeDays = brand.leadTimeDays,
            productLeadTimeConfig = productLeadTimeConfig,
        )
    }

    fun resolveEffectiveLeadTime(
        brandLowerBoundLeadTimeDays: Long?,
        brandUpperBoundLeadTimeDays: Long?,
        brandLeadTimeDays: Long?,
        productLeadTimeConfig: ProductLeadTimeConfig?,
    ): EffectiveLeadTime {
        val resolved = com.faire.product.ProductLeadTimeBoundsResolver.resolveEffectiveBoundsForItem(
            brandLowerBoundLeadTimeDays = brandLowerBoundLeadTimeDays,
            brandUpperBoundLeadTimeDays = brandUpperBoundLeadTimeDays,
            productOverrideLowerBoundLeadTimeDays = productLeadTimeConfig?.lowerBoundLeadTimeDays,
            productOverrideUpperBoundLeadTimeDays = productLeadTimeConfig?.upperBoundLeadTimeDays,
        )

        return EffectiveLeadTime(
            lowerBoundLeadTimeDays = resolved.lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = resolved.upperBoundLeadTimeDays,
            leadTimeDays = if (productLeadTimeConfig != null) {
                resolved.upperBoundLeadTimeDays ?: brandLeadTimeDays
            } else {
                brandLeadTimeDays
            },
        )
    }

    data class EffectiveLeadTime(
        val lowerBoundLeadTimeDays: Long?,
        val upperBoundLeadTimeDays: Long?,
        val leadTimeDays: Long?,
    )
}
