package com.faire.product_promo_messages

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.core.session.SessionData
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric.Endpoint.PRODUCT_PROMO_MESSAGES
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.pdp.margin_flag.GoodMarginFlagMessageGenerator
import com.faire.product_detail_page.LayoutProductToProductConverter.toProductProto
import com.faire.product_detail_page.PdpHeaderTagBadgesFetcher
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Assembles the `/product-promo-messages` response from already-resolved inputs, mirroring
 * `ProductApi.getProductPromoMessages`.
 *
 * Separate from [ProductPromoMessagesResponseFetcher] so this half is unit-testable: the fetcher owns the
 * session and the replica reads, and everything decided from their results is decided here.
 *
 * **The two assembly flags are load-bearing and must not be "simplified" to match
 * [com.faire.product_detail_page.producers.ProductPromoMessagesProducer].** That producer serves the header tag
 * badge path and passes `hideBrandPromoFreeShipping = true` with
 * `suppressBannersUnderAboveTheFoldRedesign = false`; this caller passes the opposite of both. The badge path's
 * output is not a subset of this one — suppression skips work rather than filtering output — so the two calls
 * cannot be collapsed into one call plus a post-filter.
 *
 * `headerTagBadges` is filled by [PdpHeaderTagBadgesFetcher] after the rest of the response is shaped, as the
 * monolith decorates it after `PdpShippingAndReturnPoliciesSectionService` returns.
 *
 * The brand minimum comes from [LayoutBrandMinimumsRetailerFetcher] rather than the [Retailer] proto, for the
 * reason recorded on [com.faire.product_detail_page.producers.ProductPromoMessagesProducer]:
 * `Retailer.orderMinimumOverrides` is always empty here, and an empty override list computes a non-zero minimum
 * where an override should short-circuit it to zero.
 */
@Singleton
internal class ProductPromoMessagesResponseAssembler @Inject constructor(
    private val brandMinimums: BrandMinimums,
    private val goodMarginFlagMessageGenerator: GoodMarginFlagMessageGenerator,
    private val layoutBrandMinimumsRetailerFetcher: LayoutBrandMinimumsRetailerFetcher,
    private val layoutImportShipmentInfoGenerator: LayoutImportShipmentInfoGenerator,
    private val pdpHeaderTagBadgesFetcher: PdpHeaderTagBadgesFetcher,
    private val pdpShippingAndReturnPoliciesSectionService: PdpShippingAndReturnPoliciesSectionService,
    private val productPromoMessagesService: ProductPromoMessagesService,
    private val settings: Settings,
    private val userSessionCurrencyProvider: CoreUserSessionCurrencyProvider,
    private val wireCache: WireCache,
) {
    fun assemble(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>?,
        sessionData: SessionData,
        retailer: Retailer?,
        brandToken: Token<BRAND>,
        brand: Brand,
        productMadeInCountry: Country?,
    ): ProductPromoMessagesResponse {
        val brandMinimum = resolveBrandMinimum(retailer, brand)

        val assembly = productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = brandMinimum,
            hideBrandPromoFreeShipping = false,
            suppressBannersUnderAboveTheFoldRedesign = true,
            includeBrandPromoModalInfo = true,
        )
        val exclusivity = assembly.exclusivity
        if (exclusivity == null) {
            PdpExclusivityStateMetric.recordSkipped(PRODUCT_PROMO_MESSAGES)
        } else {
            PdpExclusivityStateMetric.recordState(PRODUCT_PROMO_MESSAGES, exclusivity.state)
        }
        val promoMessages = assembly.messages

        val guaranteedFreeShippingText = if (shouldAppendGuaranteedFreeShipping(sessionData)) {
            promoMessages.singleOrNull { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }?.text
        } else {
            null
        }

        val madeInCountry = productMadeInCountry ?: Country.fromIsoCode(brand.madeIn)
        val shipsFromText = layoutImportShipmentInfoGenerator.generateForProductPage(
            retailer = retailer,
            brand = brand,
            productToken = productToken,
            madeInCountry = madeInCountry,
        ).message.text

        val (filteredPromoMessages, importShipmentInfo) = if (guaranteedFreeShippingText != null) {
            Pair(
                promoMessages.filter { it.type != GUARANTEED_FREE_SHIPPING_THRESHOLD },
                shipsFromText?.let { "$it, $guaranteedFreeShippingText" },
            )
        } else {
            Pair(promoMessages, shipsFromText)
        }

        return pdpShippingAndReturnPoliciesSectionService.generateProductPromoMessagesResponse(
            retailer = retailer,
            brand = brand,
            promoMessages = filteredPromoMessages,
            importShipmentInfo = importShipmentInfo,
            brandMinimum = brandMinimum,
        ).copy(
            headerTagBadges = pdpHeaderTagBadgesFetcher.fetch(
                productToken = productToken,
                brandToken = brandToken,
                brand = brand,
                retailer = retailer,
            ),
            brandPromoModalInfo = assembly.brandPromoModalInfo,
            marginFlag = if (optionToken != null && retailer != null) {
                goodMarginFlagMessageGenerator.generate(
                    optionToken = optionToken,
                    sessionData = sessionData,
                    retailer = retailer,
                ) {
                    wireCache.getProduct(productToken).toProductProto(orderabilityCounts = null)
                }
            } else {
                null
            },
        )
    }

    private fun shouldAppendGuaranteedFreeShipping(sessionData: SessionData): Boolean {
        return sessionData.retailerToken != null &&
            settings.get(sessionData, APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2)
    }

    private fun resolveBrandMinimum(retailer: Retailer?, brand: Brand): FaireMoney? {
        return retailer?.let { minimumRetailer ->
            brandMinimums.getEffectiveBrandMinimum(
                layoutBrandMinimumsRetailerFetcher.get(minimumRetailer, listOf(brand.token!!.toToken<BRAND>())),
                LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand),
                userSessionCurrencyProvider.get(),
            )
        }
    }
}
