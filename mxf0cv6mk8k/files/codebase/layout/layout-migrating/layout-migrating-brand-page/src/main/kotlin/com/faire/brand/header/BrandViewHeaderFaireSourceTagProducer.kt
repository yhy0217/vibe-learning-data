package com.faire.brand.header

import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.promos.toAnalyticsIdentifier
import com.faire.brand_view.BrandViewHeaderResponse.HeaderTag
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey.FAIRE_SOURCE_SURFACE_PRIMARY
import com.faire.proto.data.ColorTokenKey.FAIRE_SOURCE_SURFACE_PRIMARY_INVERSE
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.FAIRE_SOURCE_CARDS
import com.faire.proto.data.PromoDisplayText.CtaNavigationAction
import com.faire.proto.data.PromoDisplayText.DeferredToClientAction
import com.faire.proto.data.PromoDisplayText.PromoType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class BrandViewHeaderFaireSourceTagProducer @Inject internal constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
    ): HeaderTag? {
        if (!isFaireSourceEligibleRetailer || !faireFulfillmentEligibilityChecker.isFaireSourceBrand(brand)) return null

        val faireSourceLabel = FaireSourceLabelProvider.generateFaireSourceLabel()

        return HeaderTag(
            label = faireSourceLabel.text,
            icon = FaireIcon(
                type = FAIRE_SOURCE_CARDS,
                colorToken = FAIRE_SOURCE_SURFACE_PRIMARY_INVERSE,
            ),
            backgroundColor = FAIRE_SOURCE_SURFACE_PRIMARY,
            ctaNavigationAction = CtaNavigationAction(
                deferredToClientAction = DeferredToClientAction(
                    faireSourceMetaData = DeferredToClientAction.FaireSourceMetaData(),
                ),
            ),
            analyticsIdentifier = PromoType.FAIRE_SOURCE_ELIGIBLE.toAnalyticsIdentifier(),
        )
    }
}
