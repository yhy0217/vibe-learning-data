package com.faire.brand.header

import com.faire.brand.header.producer_qualifiers.ShouldShowDdpWhitelistedInfo
import com.faire.brand.promos.toAnalyticsIdentifier
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.PromoDisplayText.CtaNavigationAction
import com.faire.proto.data.PromoDisplayText.PromoType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderDdpTagProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(@ShouldShowDdpWhitelistedInfo shouldShowDdpWhitelistedInfo: Boolean): HeaderTag? {
        if (!shouldShowDdpWhitelistedInfo) return null

        val label = stringTranslator.get("brand_view.header.tag.ddp.label")

        return HeaderTag(
            label = label,
            ctaText = stringTranslator.get("brand_view.header.tag.ddp.cta_text"),
            ctaNavigationAction = CtaNavigationAction(
                openModalAction = PromoDisplayText.OpenModalAction(
                    modalInfo = PromoDisplayText.PromoModalInfo(
                        title = label,
                        description = stringTranslator.get("brand_view.header.tag.ddp.modal_description"),
                    ),
                ),
            ),
            analyticsIdentifier = PromoType.DELIVERED_DUTIES_PAID.toAnalyticsIdentifier(),
        )
    }
}
