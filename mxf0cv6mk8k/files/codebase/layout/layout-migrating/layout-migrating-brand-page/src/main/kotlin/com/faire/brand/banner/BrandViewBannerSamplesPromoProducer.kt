@file:TagProductArea(ProductArea.BRAND_PAGE_HEADER)

package com.faire.brand.banner

import com.faire.brand.promos.CondensedClientNavigationActionDisplayInfo
import com.faire.brand.promos.PromoDisplayInfo
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.PromoDisplayText.PromoType.SAMPLES
import com.faire.proto.data.Retailer
import com.faire.samples.BrandSampleProgramFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.ColorTokenKey.DECORATIVE_ICON_30 as STANDARD_PROMO_ICON_COLOR
import com.faire.proto.data.ColorTokenKey.DECORATIVE_TINT_30 as STANDARD_PROMO_BACKGROUND_COLOR

@Singleton
class BrandViewBannerSamplesPromoProducer @Inject internal constructor(
    private val brandSampleProgramFetcher: BrandSampleProgramFetcher,
    private val stringTranslator: StringTranslator,
) : Producer {

    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        retailer: Retailer?,
    ): PromoDisplayInfo? {
        val retailerToken = retailer?.token?.toToken<TokenType.RETAILER>()

        val brandSampleProgram = brandSampleProgramFetcher.fetch(brandToken, retailerToken).copy(banner = null)

        val samplesDisplayText = createSamplesDisplayText(
            isSamplingEnabledForBrandAndSession = brandSampleProgram.isSamplesEnabledForSession == true,
        )

        return samplesDisplayText
    }

    private fun createSamplesDisplayText(
        isSamplingEnabledForBrandAndSession: Boolean,
    ): PromoDisplayInfo? {
        if (!isSamplingEnabledForBrandAndSession) return null

        return CondensedClientNavigationActionDisplayInfo.samplesRequestFlow(
            title = stringTranslator.get("sample_requests.brand_view.promo_card_title"),
            type = SAMPLES,
            ctaText = stringTranslator.get("sample_requests.brand_view.promo_card_cta_text"),
            icon = FaireIcon(
                type = FaireIcon.Type.TWINKLE,
                colorToken = STANDARD_PROMO_ICON_COLOR,
                backgroundColorToken = STANDARD_PROMO_BACKGROUND_COLOR,
            ),
        )
    }
}
