package com.faire.brand.banner

import com.faire.brand.header.producer_qualifiers.IsFbfBenefitsRetailer
import com.faire.brand.promos.CondensedClientNavigationActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.FAIRE_SOURCE_CARDS
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val FAIRE_SOURCE_ICON = FaireIcon(
    type = FAIRE_SOURCE_CARDS,
    color = "#735B21",
    backgroundColor = "#F6F2E8",
)

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class BrandViewBannerFaireSourceProducer @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        @IsFbfBenefitsRetailer isFbfBenefitsRetailer: Boolean,
    ): PromoDisplayInfo? {
        // If the brand is inactive, we only get back a few fields for the brand when fetching from RealBrandUtils query
        // so brand.active and brand.fulfilledByFaireStatus are null in this case
        val isFbfBenefitsBrand = when (val status = brand.fulfilledByFaireStatus) {
            null -> if (brand.active == null) false else throw IllegalStateException("Brand fulfilledByFaireStatus is null")
            else -> faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(status)
        }

        val isForFbfBenefits = isFbfBenefitsRetailer && isFbfBenefitsBrand

        if (!isForFbfBenefits) {
            return null
        }

        return CondensedClientNavigationActionDisplayInfo.faireSource(
            title = stringTranslator.get("brand_page.faire_source.banner.title"),
            ctaText = stringTranslator.get("brand_view.promo.cta.see_details"),
            icon = FAIRE_SOURCE_ICON,
        )
    }
}
