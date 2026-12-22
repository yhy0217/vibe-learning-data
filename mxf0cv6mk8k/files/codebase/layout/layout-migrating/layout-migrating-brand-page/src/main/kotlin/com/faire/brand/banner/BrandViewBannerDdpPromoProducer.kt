@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.header.producer_qualifiers.ShouldShowDdpWhitelistedInfo
import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.GLOBE
import com.faire.proto.data.PromoDisplayText.PromoType.DELIVERED_DUTIES_PAID
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val DDP_ICON = FaireIcon(type = GLOBE)

@Singleton
class BrandViewBannerDdpPromoProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(@ShouldShowDdpWhitelistedInfo shouldShowDdpWhitelistedInfo: Boolean): PromoDisplayInfo? {
        if (!shouldShowDdpWhitelistedInfo) return null

        val label = stringTranslator.get("brand_view.header.tag.ddp.label")

        return CondensedModalActionDisplayInfo(
            title = label,
            type = DELIVERED_DUTIES_PAID,
            ctaText = stringTranslator.get("brand_view.header.tag.ddp.cta_text"),
            icon = DDP_ICON,
            promoModalDetails = CondensedModalActionDisplayInfo.PromoModalDetails(
                icon = DDP_ICON,
                title = label,
                description = stringTranslator.get("brand_view.header.tag.ddp.modal_description"),
                details = listOf(),
            ),
        )
    }
}
