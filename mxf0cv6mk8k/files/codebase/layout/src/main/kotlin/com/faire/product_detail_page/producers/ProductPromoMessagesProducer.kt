package com.faire.product_detail_page.producers

import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.ProductHeaderTagBadgeRetailer
import com.faire.product_detail_page.producers.qualifiers.ProductPromoMessages
import com.faire.product_promo_messages.ProductPromoMessagesService
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Produces the ordered list of PDP promo messages, mirroring the data served by
 * `/api/product/{productToken}/product-promo-messages` so the promo header-tag badges stay in step with the
 * inline promo line.
 *
 * **Both flags passed below are load-bearing and must not be "simplified".**
 * `suppressBannersUnderAboveTheFoldRedesign = false` is why this list is still populated under the redesign:
 * `ProductHeaderTagBadgesProducer` re-parses these messages into badges, so suppressing them here removes the
 * badges rather than just the banners. `hideBrandPromoFreeShipping = true` is likewise deliberate. Neither is
 * local configuration; both are cross-producer coupling.
 *
 * The brand minimum comes from [LayoutBrandMinimumsRetailerFetcher] rather than the `Retailer` proto, because
 * `Retailer.orderMinimumOverrides` is always empty in this service and an empty override list computes a non-zero
 * minimum where an override should short-circuit it to zero.
 *
 * [Retailer] is the endpoint snapshot ([ProductHeaderTagBadgeRetailer]), not the later unqualified `Retailer?`
 * produced by the nested exclusivity graph. Same token, different snapshot.
 */
@Singleton
internal class ProductPromoMessagesProducer @Inject constructor(
    private val brandMinimums: BrandMinimums,
    private val layoutBrandMinimumsRetailerFetcher: LayoutBrandMinimumsRetailerFetcher,
    private val productPromoMessagesService: ProductPromoMessagesService,
    private val settings: Settings,
    private val userSessionCurrencyProvider: CoreUserSessionCurrencyProvider,
) : Producer {
    @Produces
    @ProductPromoMessages
    fun produces(
        productToken: Token<PRODUCT>,
        @ProductHeaderTagBadgeRetailer retailer: Retailer?,
        brand: Brand,
        sessionData: SessionData,
    ): List<InformationMessage> {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return listOf()
        if (!PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)) return listOf()

        val brandMinimum = retailer?.let { minimumRetailer ->
            brandMinimums.getEffectiveBrandMinimum(
                layoutBrandMinimumsRetailerFetcher.get(
                    minimumRetailer,
                    listOf(brand.token!!.toToken<BRAND>()),
                ),
                LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand),
                userSessionCurrencyProvider.get(),
            )
        }

        return productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = brandMinimum,
            hideBrandPromoFreeShipping = true,
            suppressBannersUnderAboveTheFoldRedesign = false,
        ).messages
    }
}
