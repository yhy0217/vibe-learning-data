@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.CondensedModalActionDisplayInfo.PromoModalDetails
import com.faire.brand.promos.CondensedModalActionDisplayInfo.PromoModalDetails.CtaLink
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageNextOrderReturnEligibilityChecker
import com.faire.category.CategoryNames
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.NEXT_ORDER_RETURN_ELIGIBLE
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_30 as STANDARD_PROMO_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_TINT_30 as STANDARD_PROMO_BACKGROUND_COLOR

@Singleton
class BrandViewBannerNextOrderReturnEligibleProducer @Inject internal constructor(
    private val nextOrderReturnEligibilityChecker: BrandPageNextOrderReturnEligibilityChecker,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val stringTranslator: StringTranslator,

) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        retailer: Retailer?,
    ): PromoDisplayInfo? {
        val brandToken = brand.token!!.toToken<BRAND>()

        return if (retailer != null
            && nextOrderReturnEligibilityChecker.hasNextOrderEligibility(retailer.token!!.toToken<TokenType.RETAILER>(), brandToken)
        ) {
            createNextOrderReturnEligible()
        } else {
            null
        }
    }

    private fun createNextOrderReturnEligible(): PromoDisplayInfo {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val title = stringTranslator.get("brand_view.next_order_return_eligible.label")
        val description = stringTranslator.get("brand_view.next_order_return_eligible.expanded")
        val ctaText = stringTranslator.get("brand_view.next_order_return_eligible.cta")
        val ctaLink = urlFactory.categoryPage(CategoryNames.NEXT_ORDER_RETURN_ELIGIBLE).toString()
        val icon = FaireIcon(
            type = FaireIcon.Type.BOOKMARK_TAG,
            colorToken = STANDARD_PROMO_ICON_COLOR,
            backgroundColorToken = STANDARD_PROMO_BACKGROUND_COLOR,
        )

        return CondensedModalActionDisplayInfo(
            title = title,
            promoModalDetails = PromoModalDetails(
                icon = icon,
                title = stringTranslator.get("brand_view.promo_details_modal.title"),
                description = description,
                details = listOf(),
                ctaLink = CtaLink(
                    text = ctaText,
                    url = ctaLink,
                ),
            ),
            type = NEXT_ORDER_RETURN_ELIGIBLE,
            ctaText = stringTranslator.get("brand_view.promo.cta.learn_more"),
            icon = icon,
        )
    }
}
