// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.brand.fromBrand
import com.faire.brand.fromRetailer
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.session.RequestInformation
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.FAIRE_FUNDED_PROMO_BANNER
import com.faire.proto.data.InformationMessage.Type.FAIRE_SOURCE_BANNER
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNDER_THRESHOLD
import com.faire.proto.data.InformationMessage.Type.INSIDER_UNPAID_NOTICE
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.MARKET_PROMO
import com.faire.proto.data.InformationMessage.Type.TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.insider.fromBrand
import com.faire.retailers.insider.fromRetailer
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver
import jakarta.inject.Inject

private val INSIDER_PROMO_MESSAGE_TYPES = listOf(INSIDER_UPSELL, INSIDER_UNDER_THRESHOLD, INSIDER_UNPAID_NOTICE)
private val ALLOWED_PROMO_MESSAGE_TYPES = INSIDER_PROMO_MESSAGE_TYPES +
    MARKET_PROMO +
    // Brand discount promos are now typed BRAND_PROMO (previously untyped, retained via the type == null
    // clause below). Keep them displayed as-is on the PDP instead of reformatting them to bottom info text.
    BRAND_PROMO +
    GUARANTEED_FREE_SHIPPING_THRESHOLD +
    FAIRE_SOURCE_BANNER +
    TERMS_AND_FREE_RETURNS_ON_FIRST_ORDER

private val logger = Logger.getLogger(ProductArea.RETAILER_ONBOARDING)

internal class RealPdpShippingAndReturnPoliciesSectionService @Inject constructor(
    private val productPromoMessagesService: ProductPromoMessagesService,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val faireDirectBenefitsFetcher: FaireDirectBenefitsFetcher,
    private val freeShippingService: FreeShippingService,
) : PdpShippingAndReturnPoliciesSectionService {
    override fun getInfoTextToDisplayInPdp(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        isMobileApp: Boolean,
    ): List<InformationMessage> {
        val promoMessages = productPromoMessagesService.getProductInfoTextMessages(
            retailer = retailer,
            productToken = productToken,
            brand = brand,
        )

        // only convert specified promo messages to info texts in PDP
        val promoMessagesToReformat = promoMessages.subtract(
            getPromoMessagesToDisplayInPdp(
                promoMessages = promoMessages,
                isMobileApp = isMobileApp,
                shouldIncludeInsiderPromoMessage = true,
            ).toSet(),
        )
        if (promoMessagesToReformat.size < promoMessages.size) {
            logger.error(
                message = "more messages returned on getInfoTextToDisplayInPdp than necessary",
                metadata = mapOf(
                    "calculatedMessagesCount" to promoMessages.size,
                    "returnedMessagesCount" to promoMessagesToReformat.size,
                    "unexpectedMessages" to promoMessages.subtract(promoMessagesToReformat.toSet()),
                ),
            )
        }
        return convertPromoMessageToInfoText(promoMessagesToReformat)
    }

    override fun generateProductPromoMessagesResponse(
        retailer: Retailer?,
        brand: Brand,
        promoMessages: List<InformationMessage>,
        importShipmentInfo: String?,
        brandMinimum: FaireMoney?,
    ): ProductPromoMessagesResponse {
        val isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true

        val trialNuxBanner = getTrialNuxBanner(retailer, brand, brandMinimum)
        val shouldReplaceInsiderBannerWithLabel = retailer?.hasActiveInsiderMembership() ?: false
        val allowedPromoMessages = getPromoMessagesToDisplayInPdp(
            promoMessages = promoMessages,
            isMobileApp = isMobileApp,
            shouldIncludeInsiderPromoMessage = !shouldReplaceInsiderBannerWithLabel && trialNuxBanner == null,
        )
        if (allowedPromoMessages.size < promoMessages.size) {
            logger.warn(
                message = "more messages returned on getProductPromoMessages than necessary",
                metadata = mapOf(
                    "calculatedMessagesCount" to promoMessages.size,
                    "returnedMessagesCount" to allowedPromoMessages.size,
                    "unexpectedMessages" to promoMessages.subtract(allowedPromoMessages.toSet()),
                ),
            )
        }

        val insiderLabel = if (trialNuxBanner == null) {
            getInsiderLabel(retailer, brand, brandMinimum, shouldReplaceInsiderBannerWithLabel)
        } else {
            null
        }
        return ProductPromoMessagesResponse(
            promoMessages = allowedPromoMessages + listOfNotNull(trialNuxBanner),
            importShipmentInfo = importShipmentInfo,
            insiderLabel = insiderLabel,
        )
    }

    /** Messages that should NOT be converted to info text and displayed without change on PDP as is follow criteria:
     * 1. If the message is in ALLOWED_PROMO_MESSAGE_TYPES, display directly
     * 2. Messages at the bottom, apart from FAIRE_FUNDED_PROMO_BANNER, should be converted to an info text instead.
     * 3. DEFAULT position messages with style PROMO should be displayed as is.
     * 4. Exclusivity promo messages should be displayed on mobile app as is without converting to an info text.
     * By so, the main updates are on the messages at the bottom of the screen, without changing the ones at the top.
     * */
    private fun getPromoMessagesToDisplayInPdp(
        promoMessages: List<InformationMessage>,
        isMobileApp: Boolean,
        shouldIncludeInsiderPromoMessage: Boolean = true,
    ): List<InformationMessage> {
        val filteredMessageTypes = if (!shouldIncludeInsiderPromoMessage) {
            ALLOWED_PROMO_MESSAGE_TYPES.filterNot { it in INSIDER_PROMO_MESSAGE_TYPES }
        } else {
            ALLOWED_PROMO_MESSAGE_TYPES
        }
        return promoMessages.filter { message ->
            message.type in filteredMessageTypes ||
                message.type == null ||
                (message.position == InformationMessage.Position.BOTTOM && message.type == FAIRE_FUNDED_PROMO_BANNER) ||
                (message.position == InformationMessage.Position.DEFAULT && message.style == Style.PROMO) ||
                (isMobileApp && message.type == InformationMessage.Type.EXCLUSIVITY_PROMO_BANNER)
        }
    }

    private fun convertPromoMessageToInfoText(promoMessages: Set<InformationMessage>): List<InformationMessage> {
        return promoMessages.map {
            it.copy(style = Style.REGULAR, position = InformationMessage.Position.BOTTOM)
        }
    }

    private fun getInsiderLabel(
        retailer: Retailer?,
        brand: Brand,
        brandMinimum: FaireMoney?,
        shouldAddInsiderLabel: Boolean,
    ): InsiderLabel? {
        if (!shouldAddInsiderLabel) return null
        val brandToken = brand.token!!.toToken<TokenType.BRAND>()

        return retailer?.let { retailerInstance ->
            if (InsiderFreeShippingDedupResolver.shouldSuppressInsider(
                    retailerInstance,
                    brand,
                    freeShippingService,
                )
            ) {
                return@let null
            }

            val insiderRetailer = CoreInsiderBenefitService.InsiderBenefitServiceRetailer.fromRetailer(retailerInstance)
            val insiderBrand = CoreInsiderBenefitService.InsiderBenefitsFetcherBrand.fromBrand(brand)
            val insiderBrandBenefits = insiderBenefitService.getBenefitsByBrands(
                insiderRetailer,
                listOf(insiderBrand),
            )

            val hasFaireDirect = hasFaireDirectFreeShippingWithBrand(
                retailer = retailerInstance,
                brand = brand,
            )

            insiderBrandLabelBuilder.getProductPageLabels(
                retailer = insiderRetailer,
                insiderBrandBenefits = insiderBrandBenefits,
                minimumsByBrand = mapOf(brandToken to brandMinimum),
                hasFaireDirect = hasFaireDirect,
            )[brandToken]?.insiderLabel
        }
    }

    private fun getTrialNuxBanner(
        retailer: Retailer?,
        brand: Brand,
        brandMinimum: FaireMoney?,
    ): InformationMessage? {
        if (retailer == null) return null
        return insiderBrandLabelBuilder.buildProductPageTrialNuxBanner(retailer, brand, brandMinimum)
    }

    private fun hasFaireDirectFreeShippingWithBrand(retailer: Retailer, brand: Brand): Boolean {
        val retailerToken = retailer.token
        val brandToken = brand.token
        return if (retailerToken != null && brandToken != null) {
            faireDirectBenefitsFetcher.hasFaireDirectFreeShippingWithBrand(
                brandToken = brandToken.toToken(),
                retailerToken = retailerToken.toToken(),
            )
        } else {
            false
        }
    }
}
