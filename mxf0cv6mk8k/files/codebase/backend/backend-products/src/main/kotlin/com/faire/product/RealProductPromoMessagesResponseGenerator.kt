package com.faire.product

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.brand.ImportShipmentInfoGenerator
import com.faire.brand.fromBrand
import com.faire.brand.fromRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.pdp.PdpHeaderTagBadgesFetcher
import com.faire.pdp.margin_flag.GoodMarginFlagMessageGenerator
import com.faire.persistence.Transactor
import com.faire.proto.data.Brand
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shapes the `/product-promo-messages` response: message assembly, the exclusivity merge, the
 * guaranteed-free-shipping suffix, the ships-from line, and the header tag badge row.
 *
 * Extracted from `ProductApi`, which had accumulated this in its own body along with the seven dependencies it
 * needs. An API class should marshal a request and delegate; the endpoint now resolves the session, retailer and
 * owning brand and calls [generate]. The destination sits next to
 * [RealPdpShippingAndReturnPoliciesSectionService], which this composes and which already owned the adjacent
 * step.
 *
 * Reachability is the other reason: the Layout port of this endpoint needs the logic callable from something
 * other than a JAX-RS class in `backend-products`, and `ProductPromoMessagesProducer` in the PDP producer graph
 * already performs the same brand-minimum resolution and exclusivity merge outside an API class.
 */
@Singleton
internal class RealProductPromoMessagesResponseGenerator @Inject constructor(
    private val brandMinimums: BrandMinimums,
    private val goodMarginFlagMessageGenerator: GoodMarginFlagMessageGenerator,
    private val importShipmentInfoGenerator: ImportShipmentInfoGenerator,
    private val pdpHeaderTagBadgesFetcher: PdpHeaderTagBadgesFetcher,
    private val pdpShippingAndReturnPoliciesSectionService: PdpShippingAndReturnPoliciesSectionService,
    private val productPromoMessagesService: ProductPromoMessagesService,
    private val settings: Settings,
    private val transactor: Transactor,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val wireCache: WireCache,
) : ProductPromoMessagesResponseGenerator {
    override fun generate(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>?,
        sessionData: SessionData,
        retailer: Retailer?,
        brandToken: Token<BRAND>,
        brand: Brand,
    ): ProductPromoMessagesResponse {
        val brandMinimum = retailer?.let { minimumRetailer ->
            brandMinimums.getEffectiveBrandMinimum(
                BrandMinimums.BrandMinimumsRetailer.fromRetailer(minimumRetailer),
                BrandMinimums.BrandMinimumsBrand.fromBrand(brand),
                userSessionCurrencyProvider.get(),
            )
        }

        val exclusivityPromoMessage = productPromoMessagesService.getExclusivityPromoMessage(retailer, brand)
        val assembly = productPromoMessagesService.getProductPromoMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
            brandMinimum = brandMinimum,
            suppressBannersUnderAboveTheFoldRedesign = true,
            hasExclusivityPromoMessage = exclusivityPromoMessage != null,
            includeBrandPromoModalInfo = true,
        )
        val promoMessages = ExclusivityMessageMerger.merge(
            assembly = assembly,
            exclusivityPromoMessage = exclusivityPromoMessage,
        )

        val shouldAppendGuaranteedFreeShippingToShipsFrom = if (sessionData.retailerToken != null) {
            settings.get(sessionData, APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2)
        } else {
            false
        }
        val guaranteedFreeShippingText = if (shouldAppendGuaranteedFreeShippingToShipsFrom) {
            promoMessages.singleOrNull { it.type == GUARANTEED_FREE_SHIPPING_THRESHOLD }?.text
        } else {
            null
        }

        val productMadeIn = transactor.callReplicaReadOnly { session ->
            ProductQueries.getMadeInCountry(session, setOf(productToken)).values.firstOrNull()
                ?: brand.madeIn?.let { Country.fromIsoCode(it) }
        }

        val shipsFromText = importShipmentInfoGenerator.generateForProductPage(
            retailer = retailer,
            brand = brand,
            productToken = productToken,
            madeInCountry = productMadeIn,
        ).message?.text
        // Temporary logic for Guaranteed Free Shipping Thresholds while mobile handles Phoenix Migration. This will be
        // removed after Phoenix Migration is completed and mobile features are implemented.
        val (filteredPromoMessages, importShipmentInfo) = if (guaranteedFreeShippingText != null) {
            val filteredPromoMessages = promoMessages.filter { it.type != GUARANTEED_FREE_SHIPPING_THRESHOLD }
            val importShipmentInfo = shipsFromText?.let { "$it, $guaranteedFreeShippingText" }
            Pair(filteredPromoMessages, importShipmentInfo)
        } else {
            Pair(promoMessages, shipsFromText)
        }
        val marginFlag = optionToken?.let { selectedOptionToken ->
            goodMarginFlagMessageGenerator.generate(
                product = wireCache.getProduct(productToken),
                optionToken = selectedOptionToken,
                sessionData = sessionData,
                retailer = retailer,
            )
        }

        return pdpShippingAndReturnPoliciesSectionService.generateProductPromoMessagesResponse(
            retailer = retailer,
            brand = brand,
            promoMessages = filteredPromoMessages,
            importShipmentInfo = importShipmentInfo,
            brandMinimum = brandMinimum,
        ).copy(
            marginFlag = marginFlag,
            headerTagBadges = pdpHeaderTagBadgesFetcher.fetch(
                productToken = productToken,
                brandToken = brandToken,
                brand = brand,
                retailer = retailer,
            ),
            brandPromoModalInfo = assembly.brandPromoModalInfo,
        )
    }
}
