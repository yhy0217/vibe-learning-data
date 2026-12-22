package com.faire.brand

import com.faire.brand.promos.PromoDisplayInfo

data class BrandViewExclusivityData(
    val promoCard: PromoDisplayInfo?,
    val brandInfoCtaText: String?,
    val brandInfoCtaLink: String?,
)
