package com.faire.brand.banner

import com.faire.brand.promos.CondensedModalActionDisplayInfo
import com.faire.brand.promos.CondensedModalActionDisplayInfo.PromoModalDetails
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.brand.seams.BrandPageUniversalTermsEligibilityChecker
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.UNIVERSAL_TERMS
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val UNIVERSAL_TERMS_ICON = FaireIcon(
    type = FaireIcon.Type.PAYMENT_PLAN,
    colorToken = ColorTokenKey.CORE_ICON_SUCCESS,
    backgroundColorToken = ColorTokenKey.CORE_SURFACE_SUCCESS,
)

@Singleton
class BrandViewBannerUniversalTermsProducer @Inject internal constructor(
    private val universalTermsEligibilityChecker: BrandPageUniversalTermsEligibilityChecker,
    private val stringTranslator: StringTranslator,
) : Producer {
    @Produces
    fun produce(
        brand: Brand,
        retailer: Retailer?,
    ): PromoDisplayInfo? {
        val retailerToken = retailer?.token ?: return null
        val brandToken = brand.token ?: return null
        val isEligible = universalTermsEligibilityChecker.isUniversalTermsFirstOrderEligible(
            retailerToken = retailerToken.toToken<RETAILER>(),
            brandToken = brandToken.toToken<BRAND>(),
        )
        if (!isEligible) return null

        return CondensedModalActionDisplayInfo(
            title = stringTranslator.get("brand_view.universal_terms.label"),
            type = UNIVERSAL_TERMS,
            ctaText = stringTranslator.get("brand_view.universal_terms.cta"),
            icon = UNIVERSAL_TERMS_ICON,
            promoModalDetails = PromoModalDetails(
                icon = UNIVERSAL_TERMS_ICON,
                title = stringTranslator.get("brand_view.universal_terms.modal_title"),
                description = stringTranslator.get("brand_view.universal_terms.modal_description"),
                details = listOf(),
            ),
        )
    }
}
