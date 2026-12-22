package com.faire.brand.header

import com.faire.brand.BrandPageFreeShippingData
import com.faire.brand.promos.toAnalyticsIdentifier
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.core.session.SessionData
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.PromoDisplayText.CtaNavigationAction
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction
import com.faire.proto.data.PromoDisplayText.PromoType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class BrandViewHeaderGuaranteedFreeShippingTagProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData,
        freeShippingData: BrandPageFreeShippingData,
    ): HeaderTag? {
        if (sessionData.isLoggedOut) return null
        val freeShippingInfo = freeShippingData.freeShippingInfo ?: return null

        return HeaderTag(
            label = stringTranslator.get(
                "brand_view.guaranteed_free_shipping_threshold.short_title",
                freeShippingInfo.freeShippingThreshold,
            ),
            ctaNavigationAction = CtaNavigationAction(
                deferredToClientAction = DeferredToClientAction(
                    guaranteedFreeShippingMetaData = DeferredToClientAction.GuaranteedFreeShippingMetaData(),
                ),
            ),
            analyticsIdentifier = PromoType.GUARANTEED_FREE_SHIPPING_THRESHOLD.toAnalyticsIdentifier(),
        )
    }
}
