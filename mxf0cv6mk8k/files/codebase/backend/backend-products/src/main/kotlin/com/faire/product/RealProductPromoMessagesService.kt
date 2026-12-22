// WARN: backend-product-owners guarded. This serves retailer Product Detail Page
// traffic, which belongs here. If you route brand traffic or brand-facing behavior
// through this path, explain in the PR why it belongs in backend rather than catalogs.

@file:TagProductArea(ProductArea.PRODUCT_PAGE)

package com.faire.product

import com.faire.address.Country
import com.faire.brand.ImportShipmentInfoGenerator
import com.faire.brand.promos.BrandFundedPromoStringCalculator
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoCollectionService
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.BrandPromoStringCalculator.BrandPromoStringCalculatorRetailer
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PdpBrandPromoDescriptionFormatter
import com.faire.brand.promos.fromRetailer
import com.faire.brand.promos.isMarketEvent
import com.faire.carts.CartClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.runIf
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProduct
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.discountAsapOnly
import com.faire.core.protos.filterActive
import com.faire.core.protos.getHighestTier
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.protos.isFullyPreorderable
import com.faire.core.protos.isProductOrderabilityMixed
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.exclusivity_promo.ExclusivityPromoLabelBuilder
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.fbf.faire_source.FaireSourceLabelProvider.Companion.FAIRE_SOURCE_ICON_URL
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NEVER
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.pdp.PdpSetting.PDP_EXCLUSIVITY_SHIPPING_ROW_261022
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.persistence.Transactor
import com.faire.promocodes.PromoCodeRetailer
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED
import com.faire.proto.data.CurrentPromotionalEventResponse.PromotionalEvent
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireIcon.Type.VOLUME_BASED_DISCOUNT
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Position.DEFAULT
import com.faire.proto.data.InformationMessage.Style
import com.faire.proto.data.InformationMessage.Style.PROMO
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InformationMessage.Type.MARKET_PROMO
import com.faire.proto.data.InformationMessage.Type.VOLUME_PRICING
import com.faire.proto.data.Product
import com.faire.proto.data.Retailer
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.retailers.free_shipping.FreeShippingManager
import com.faire.retailers.free_shipping.FreeShippingRule
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.retailers.restrictions.RetailerRestrictionDisclaimerGenerator
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import com.faire.shipments.CoreShipmentSetting.APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2
import com.faire.shipments.FreeShippingService
import com.faire.shipments.InsiderFreeShippingDedupResolver
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.profile.ShipFromAddressResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD

private const val REGULAR_COLOUR = "333333"
private const val ORANGE_COLOUR = "7D3E1E"
private const val MERINO_BACKGROUND_COLOUR = "f9f5f0"

private val VOLUME_PRICING_ICON_URL =
    "${FASTLY_CDN_BASE_URL}/9c6b695f448c84e60881ed3ecd0536877cb6d1013fd313d08df56fcd1d950579.png"

@Singleton
internal class RealProductPromoMessagesService @Inject constructor(
    private val brandPromoCollectionFetcher: BrandPromoCollectionFetcher,
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val cartClient: CartClient,
    private val wireCache: WireCache,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
    private val userSessionCurrencyProvider: UserSessionCurrencyProvider,
    private val appliedBrandPromoCalculator: AppliedBrandPromoCalculator,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val brandPromoCollectionService: BrandPromoCollectionService,
    private val settings: Settings,
    private val faireFundedPromoService: FaireFundedPromoService,
    private val importShipmentInfoGenerator: ImportShipmentInfoGenerator,
    private val exclusivityPromoLabelBuilder: ExclusivityPromoLabelBuilder,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val retailerRestrictionDisclaimerGenerator: RetailerRestrictionDisclaimerGenerator,
    private val brandPromoDescriptions: BrandPromoDescriptions,
    private val brandFundedPromoStringCalculator: BrandFundedPromoStringCalculator,
    private val freeShippingRules: List<FreeShippingRule>,
    private val freeShippingManager: FreeShippingManager,
    private val insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val shippingRateCardFetcher: BrandShippingZoneFetcher,
    private val shippingAddressResolver: ShippingAddressResolver,
    private val brandLowestTierFreeShippingPromoFetcher: BrandLowestTierFreeShippingPromoFetcher,
    private val moneyChanger: MoneyChanger,
    private val moneyFormatter: MoneyFormatter,
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val transactor: Transactor,
    private val shipFromAddressResolver: ShipFromAddressResolver,
    private val freeShippingService: FreeShippingService,
    private val universalTermsPromoMessageResolver: UniversalTermsPromoMessageResolver,
    private val pdpBrandPromoDescriptionFormatter: PdpBrandPromoDescriptionFormatter,
) : ProductPromoMessagesService {
    override fun getProductInfoTextMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
    ): List<InformationMessage> {
        val product = wireCache.getProduct(productToken)
        val retailerCountry = Country.from(retailer?.defaultShippingAddress?.country)
        val brandToken = brand.token!!.toToken<BRAND>()
        val shipFromCountry = transactor.callReplicaReadOnly { session ->
            shipFromAddressResolver.getShipFromCountry(session, brandToken) ?: Country.USA
        }

        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true

        val promoCodeRetailer = retailer?.let { PromoCodeRetailer.fromRetailer(it) }
        val freeShippingStatuses = promoCodeRetailer?.let { promoCodeRetailer ->
            freeShippingRules.mapNotNull { it.validate(promoCodeRetailer) }
        } ?: listOf()

        val firstOrderPromoMessage = retailer?.let {
            getFirstOrderBenefitPromoMessage(it, product, brand, isMobileApp, freeShippingStatuses)
        }
        val exclusivityPromoMessage = getExclusivityPromoMessage(retailer, brand)
        val freeShippingMessages = importShipmentInfoGenerator
            .getShippingAndDutiesMessages(
                retailer = retailer,
                brand = brand,
                isProductPage = true,
                isGeneratingInfoText = true,
            )

        val restrictionMessage = retailerCountry?.let { country ->
            retailerRestrictionDisclaimerGenerator.getInformationMessage(
                fromCountry = shipFromCountry,
                toCountry = country,
                taxonomyType = product.taxonomyType,
            )
        }

        return listOfNotNull(
            firstOrderPromoMessage,
            restrictionMessage,
            exclusivityPromoMessage.takeIf { !isMobileApp },
        ) + freeShippingMessages
    }

    override fun getProductPromoMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        brandMinimum: FaireMoney?,
        hideBrandPromoFreeShipping: Boolean,
        suppressBannersUnderAboveTheFoldRedesign: Boolean,
        hasExclusivityPromoMessage: Boolean,
        includeBrandPromoModalInfo: Boolean,
    ): ProductPromoMessagesAssembly {
        val product = wireCache.getProduct(productToken)
        val brandToken = brand.token!!.toToken<BRAND>()

        val promoCodeRetailer = retailer?.let { PromoCodeRetailer.fromRetailer(it) }
        val freeShippingStatuses = promoCodeRetailer?.let { promoCodeRetailer ->
            freeShippingRules.mapNotNull { it.validate(promoCodeRetailer) }
        } ?: listOf()

        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true

        val hasFirstOrderPromoMessage = shouldShowFirstOrderFreeShippingMessage(
            retailer = retailer,
            isMobileApp = isMobileApp,
            validatedFreeShippingStatuses = freeShippingStatuses,
        ) ||
            shouldShowFreeReturnsMessage(retailer, product, brand, isMobileApp)

        val hasFaireDirect = retailer?.let { fdRetailer ->
            freeShippingManager.hasFaireDirectFreeShippingForBrand(
                retailerToken = fdRetailer.token!!.toToken(),
                brandToken = brandToken,
            )
        } ?: false
        val insiderInformationPromoMessage = retailer?.let { messagingRetailer ->
            insiderBrandLabelBuilder.buildPdpInsiderBanner(
                retailer = messagingRetailer,
                brand = brand,
                brandMinimum = brandMinimum,
                hasFaireDirect = hasFaireDirect,
                hasFirstOrderBenefit = hasFirstOrderPromoMessage,
                hasExclusivityPromoMessage = hasExclusivityPromoMessage,
                isFaireSourceBrand = faireFulfillmentEligibilityChecker.isFaireSourceBrandForRetailer(
                    brand = brand,
                    retailer = messagingRetailer,
                ),
            )?.let { banner ->
                maybeSuppressInsiderBannerForDedup(messagingRetailer, brand, banner)
            }
        }

        val faireSourcePromoMessage = maybeGetFaireSourceMessage(
            retailer = retailer,
            brand = brand,
        )

        if (suppressBannersUnderAboveTheFoldRedesign && isAboveTheFoldRedesignEnabled()) {
            return ProductPromoMessagesAssembly(
                messages = listOfNotNull(insiderInformationPromoMessage, faireSourcePromoMessage),
                exclusivitySlotOpen = false,
            )
        }

        val faireFundedPromo = retailer?.let {
            faireFundedPromoService.getFaireFundedPromos(
                brandTokens = setOf(brandToken),
                retailer = FaireFundedPromoService.FaireFundedPromoRetailer.fromRetailer(retailer),
            )[brandToken]
        }

        val freeShippingMessages = importShipmentInfoGenerator
            .getShippingAndDutiesMessages(
                retailer = retailer,
                brand = brand,
                isProductPage = true,
                isGeneratingInfoText = false,
            )

        // Insider PDP banners use style to distinguish two builder paths in CoreInsiderBrandLabelBuilder:
        // REGULAR = universal framework banner (buildUniversalPdpBanner); PROMO = verbose label
        // (maybeBuildInsiderInformationMessageForBrand). Only the universal banner suppresses
        // international shipping messages and may hide BRAND_PROMO free shipping under dedup.
        val isUniversalInsiderBanner = insiderInformationPromoMessage?.style == InformationMessage.Style.REGULAR
        val effectiveFreeShippingMessages = if (isUniversalInsiderBanner) listOf() else freeShippingMessages
        val brandPromoDetails = getBrandPromoDetails(retailer, brand, product)
        val hideGuaranteedFreeShipping = retailer != null &&
            InsiderFreeShippingDedupResolver.shouldHideGuaranteedFreeShipping(
                retailer = retailer,
                brand = brand,
                freeShippingService = freeShippingService,
                hasInsiderPdpBanner = insiderInformationPromoMessage != null,
                settings = settings,
            )
        val shouldGenerateGuaranteedFreeShippingMessage = shouldGenerateGuaranteedFreeShippingMessage(
            hasFreeShippingMessages = effectiveFreeShippingMessages.any { it.type != INSIDER_UPSELL },
            faireFundedPromo = faireFundedPromo,
        ) && !hideGuaranteedFreeShipping
        // TODO (Luke Ning): Clean up this if block after full launch
        val guaranteedFreeShippingMessage = if (shouldGenerateGuaranteedFreeShippingMessage) {
            val retailerGuaranteedShippingAddress = retailer?.let { shippingAddressResolver.resolveAddress(it) }
            val brandGuaranteedFreeShippingThresholdAmount = retailerGuaranteedShippingAddress?.let { shippingAddress ->
                shippingRateCardFetcher.getGuaranteedFreeShippingZoneMinAmount(
                    brandToken = brandToken,
                    shippingAddress = shippingAddress,
                )
            }
            val freeShippingMinimums = brandPromoDetails.mapNotNull { it.freeShippingMinimum }
            val hasLowerTierBrandPromoFreeShipping = brandLowestTierFreeShippingPromoFetcher
                .hasLowerBrandPromoDetailsFreeShippingThanFreeShippingThreshold(
                    freeShippingMinimums = freeShippingMinimums,
                    brandGuaranteedFreeShippingThresholdAmount = brandGuaranteedFreeShippingThresholdAmount,
                )

            buildGuaranteedFreeShippingMessage(
                retailer = retailer,
                hasLowerTierBrandPromoFreeShipping = hasLowerTierBrandPromoFreeShipping,
                brandGuaranteedFreeShippingThresholdAmount = brandGuaranteedFreeShippingThresholdAmount,
                shippingAddress = retailerGuaranteedShippingAddress,
            )
        } else {
            listOf()
        }

        val shouldHideCompetingFreeShippingInBrandPromos = retailer != null &&
            InsiderFreeShippingDedupResolver.shouldHideCompetingFreeShippingInBrandPromos(
                retailer = retailer,
                brand = brand,
                freeShippingService = freeShippingService,
            )

        val hideFreeShippingInBrandPromos = when {
            hideBrandPromoFreeShipping -> true
            effectiveFreeShippingMessages.isNotEmpty() -> true
            guaranteedFreeShippingMessage.isNotEmpty() -> true
            shouldHideCompetingFreeShippingInBrandPromos -> true
            shouldHideBrandPromoFreeShippingForUniversalInsiderBanner(
                retailer = retailer,
                brand = brand,
                insiderBanner = insiderInformationPromoMessage,
            ) -> true
            else -> false
        }

        val brandPromotionMessages = buildBrandPromoMessages(
            retailer = retailer,
            brandToken = brandToken,
            hideFreeShipping = hideFreeShippingInBrandPromos,
            faireFundedPromo = faireFundedPromo,
            brandPromoDetails = brandPromoDetails,
        )
        val brandPromoModalInfo = brandPromotionMessages.firstOrNull()?.takeIf { includeBrandPromoModalInfo }?.let {
            brandFundedPromoStringCalculator.getPdpPromoModalInfo(
                brandName = brand.name!!,
                retailer = retailer?.let { BrandPromoStringCalculatorRetailer(it.token!!.toToken(), it.country) },
                brandPromoDetails = brandPromoDetails,
                faireFundedPromo = faireFundedPromo,
                hideFreeShipping = hideFreeShippingInBrandPromos,
            )
        }

        val volumePricingPromoMessage = if (retailer != null) {
            maybeBuildVolumePricingPromoMessage(
                retailerToken = retailer.token!!.toToken(),
                brandToken = brandToken,
            )
        } else {
            null
        }

        val universalTermsPromoMessage = universalTermsPromoMessageResolver.resolve(
            retailer = retailer,
            product = product,
            brandToken = brandToken,
            isMobileApp = isMobileApp,
        )

        // order of messages that PDP should display in
        val productPromoMessages = listOfNotNull(
            volumePricingPromoMessage,
            insiderInformationPromoMessage,
            faireSourcePromoMessage,
        ) +
            brandPromotionMessages +
            guaranteedFreeShippingMessage +
            effectiveFreeShippingMessages +
            listOfNotNull(universalTermsPromoMessage)

        return ProductPromoMessagesAssembly(
            messages = productPromoMessages,
            exclusivitySlotOpen = isMobileApp && !isExclusivityShippingRowEnabled(),
            brandPromoModalInfo = brandPromoModalInfo,
        )
    }

    override fun getExclusivityPromoMessage(
        retailer: Retailer?,
        brand: Brand,
    ): InformationMessage? {
        val retailerToken = retailer?.token?.toToken<RETAILER>() ?: return null
        if (!settings.get(retailerToken, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915)) return null
        return exclusivityPromoLabelBuilder.buildExclusivityInfoText(
            retailerToken,
            brand.token!!.toToken(),
            brand.name!!,
        )
    }

    private fun isAboveTheFoldRedesignEnabled(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810)
    }

    private fun isExclusivityShippingRowEnabled(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, PDP_EXCLUSIVITY_SHIPPING_ROW_261022)
    }

    private fun maybeSuppressInsiderBannerForDedup(
        retailer: Retailer,
        brand: Brand,
        insiderBanner: InformationMessage,
    ): InformationMessage? = if (InsiderFreeShippingDedupResolver.shouldSuppressInsider(
            retailer,
            brand,
            freeShippingService,
        )
    ) {
        null
    } else {
        insiderBanner
    }

    private fun shouldHideBrandPromoFreeShippingForUniversalInsiderBanner(
        retailer: Retailer?,
        brand: Brand,
        insiderBanner: InformationMessage?,
    ): Boolean {
        // See isUniversalInsiderBanner above — PROMO-style verbose labels must not hide brand promos.
        if (insiderBanner?.style != InformationMessage.Style.REGULAR) return false
        val messagingRetailer = retailer ?: return false
        messagingRetailer.token?.toToken<RETAILER>() ?: return false
        if (messagingRetailer.hasActiveInsiderMembership()) return true
        return !InsiderFreeShippingDedupResolver.shouldSuppressInsider(
            messagingRetailer,
            brand,
            freeShippingService,
        )
    }

    private fun maybeBuildVolumePricingPromoMessage(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): InformationMessage? {
        if (!volumeBasedDiscountService.volumeBasedDiscountEnabled()) return null
        val effectiveTier = volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(
            retailerToken = retailerToken,
            brandToken = brandToken,
            currentOrderVolume = 0,
        )
        if (effectiveTier == VolumeBasedDiscountTierEnum.NONE) return null
        val message = stringTranslator.get("pdp.volume_pricing.promo_message", effectiveTier.discountPct())
        return InformationMessage(
            icon = FaireIcon(type = VOLUME_BASED_DISCOUNT),
            iconUrl = VOLUME_PRICING_ICON_URL,
            text = message,
            textColor = REGULAR_COLOUR,
            position = DEFAULT,
            style = PROMO,
            type = VOLUME_PRICING,
        )
    }

    /**
     * Return the PDP first order upsell message. Available options are:
     * 1. First order free shipping
     * 2. First order free returns
     */
    private fun getFirstOrderBenefitPromoMessage(
        retailer: Retailer,
        product: Product,
        brand: Brand,
        isMobileApp: Boolean,
        validatedFreeShippingStatuses: List<FreeShippingStatus>,
    ): InformationMessage? {
        return if (shouldShowFirstOrderFreeShippingMessage(
                retailer = retailer,
                isMobileApp = isMobileApp,
                validatedFreeShippingStatuses = validatedFreeShippingStatuses,
            )
        ) {
            InformationMessage(
                type = InformationMessage.Type.FIRST_ORDER_PROMO,
                style = PROMO,
                title = stringTranslator.get("pdp_page.first_order_free_shipping_banner.title"),
                titleColor = REGULAR_COLOUR,
                text = stringTranslator.get("pdp_page.first_order_free_shipping_banner.description"),
                textColor = REGULAR_COLOUR,
                backgroundColor = MERINO_BACKGROUND_COLOUR,
                position = InformationMessage.Position.BOTTOM,
            )
        } else if (shouldShowFreeReturnsMessage(retailer, product, brand, isMobileApp)) {
            InformationMessage(
                type = InformationMessage.Type.FREE_RETURNS_ON_FIRST_ORDER,
                style = Style.REGULAR,
                text = stringTranslator.get("pdp.shipping_and_policies.free_returns"),
                textColor = REGULAR_COLOUR,
                iconUrl =
                "$FAIRE_IMAGE_CDN_URL/fastly/79c4227b071a4f1b1efb98995bbe5eb44abe88f9cc7a6a7091adac348a11cbaa.png",
                position = InformationMessage.Position.BOTTOM,
            )
        } else {
            null
        }
    }

    private fun buildBrandPromoMessages(
        retailer: Retailer?,
        brandToken: Token<BRAND>,
        brandPromoDetails: List<BrandPromoDescriptions.BrandPromoDetails>,
        hideFreeShipping: Boolean,
        faireFundedPromo: FaireFundedPromo?,
    ): List<InformationMessage> {
        val promotionalEvent = nextOrActivePromotionalEventFetcher
            .getNextOrActive(retailer?.token?.let { RetailerOrBrandOrSessionIdentifier.FromRetailer(it.toToken()) })
            .promotionalEvent

        val brandHasActiveMarketPromo = brandHasActiveMarketPromo(brandToken, promotionalEvent)
        val messageStyle = getProductMessageStyle(brandHasActiveMarketPromo, promotionalEvent)
        val promoType = if (brandHasActiveMarketPromo) {
            MARKET_PROMO
        } else {
            BRAND_PROMO
        }

        val brandPromosWithUpdatedShipping = brandPromoDetails.runIf(hideFreeShipping) {
            map { brandPromoDetails ->
                val maxPromoWithUpdatedShipping = brandPromoDetails.maxPromoTierMatched.copy(
                    freeShipping = false,
                    brandToken = null,
                )
                brandPromoDetails.copy(maxPromoTierMatched = maxPromoWithUpdatedShipping)
            }
        }
        val faireFundedPromoWithUpdatedShipping = faireFundedPromo?.runIf(hideFreeShipping) {
            copy(freeShipping = false)
        }

        val promoDescription = brandPromoDescriptions.getDescriptionWithAppliedPromo(
            retailer = retailer?.let { BrandPromoDescriptions.BrandPromoDescriptionsRetailer.fromRetailer(it) },
            brandPromoDetails = brandPromosWithUpdatedShipping,
            faireFundedPromo = faireFundedPromoWithUpdatedShipping,
            hasInsiderFreeShipping = false,
            showFreeShippingOrderMinimum = true,
        )

        val promoMessage = promoDescription?.let { description ->
            InformationMessage(
                style = PROMO,
                text = if (promoType == BRAND_PROMO && retailer != null) {
                    pdpBrandPromoDescriptionFormatter.format(
                        catalogPromos = brandPromoDetails.mapNotNull { it.promoCollection },
                        description = description,
                    )
                } else {
                    description
                },
                textColor = messageStyle.textColor,
                backgroundColor = messageStyle.backgroundColor,
                iconUrl = messageStyle.imageUrl,
                type = promoType,
            )
        }
        return listOfNotNull(promoMessage)
    }

    // During market events (not FFW), the text color and style should use the promotional event styling
    private fun getProductMessageStyle(
        brandHasActiveMarketPromo: Boolean,
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent?,
    ): PromotionalEvent.Style {
        if (brandHasActiveMarketPromo) {
            return promotionalEvent?.response?.event?.mainStyle ?: PromotionalEvent.Style(textColor = REGULAR_COLOUR)
        }
        return PromotionalEvent.Style(textColor = ORANGE_COLOUR)
    }

    private fun brandHasActiveMarketPromo(
        brandToken: Token<BRAND>,
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent?,
    ): Boolean {
        val eventResponse = promotionalEvent?.response?.event

        val activeMarketEvent = promotionalEvent?.isShowtimeForRetailer == true &&
            promotionalEvent.type.isMarketEvent &&
            eventResponse != null
        val brandHasMarketPromo by lazy {
            brandPromoCollectionService.getEligiblePromoCollectionOfBrandForNextOrActivePromotionalEventFromCache(
                brandToken = brandToken,
                retailer = null,
            ) != null
        }

        return activeMarketEvent && brandHasMarketPromo
    }

    private fun getFreeShippingMinimum(brandPromos: List<BrandPromo>): FaireMoney? {
        return brandPromos.filter { it.freeShipping == true }
            .minByOrNull { it.minimumCents!! }
            ?.minimumAmount
    }

    private fun getBrandPromoDetails(
        retailer: Retailer?,
        brand: Brand,
        product: Product,
    ): List<BrandPromoDescriptions.BrandPromoDetails> {
        val promoCollections = brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(
            brandToken = product.brandToken!!.toToken(),
            retailerToken = retailer?.token?.toToken(),
        )

        val currentCart = retailer?.activeCartToken?.let {
            cartClient.fetchByToken(it.toToken(), brandTokensFilter = listOf(brand.token!!.toToken()))
        }

        // find applied brand promos
        val brandPromoCollectionDetails = if (currentCart == null) {
            promoCollections.map { BrandPromoCollectionDetail(it, appliedBrandPromo = null) }
        } else {
            val currency = userSessionCurrencyProvider.get()
            val totals by lazy(LazyThreadSafetyMode.NONE) {
                appliedBrandPromoCalculator.calculateBrandCartTotals(
                    retailer = retailer,
                    cart = currentCart,
                    brandToken = product.brandToken!!,
                    currency = currency,
                )
            }
            promoCollections.mapNotNull { promoCollection ->
                // TODO: merge this if statement condition with the else if in the future
                val filteredPromos = if (product.isFullyPreorderable()) {
                    promoCollection.promos.filterNot { it.discountAsapOnly() }
                } else if (product.isProductOrderabilityMixed()) {
                    promoCollection.promos.filter { it.shipAvailability != ONLY_IMMEDIATE_PRODUCTS_DISCOUNTED }
                } else {
                    promoCollection.promos
                }

                if (filteredPromos.isEmpty()) return@mapNotNull null
                val filteredPromoCollection = promoCollection.copy(promos = filteredPromos)

                val appliedPromo = appliedBrandPromoCalculator.selectAppliedBrandPromo(
                    retailerToken = currentCart.retailerToken,
                    promoCollection = filteredPromoCollection,
                    totals = totals,
                )
                BrandPromoCollectionDetail(promoCollection, appliedPromo)
            }
        }

        return brandPromoCollectionDetails.map { promoDetail ->
            BrandPromoDescriptions.BrandPromoDetails(
                maxPromoTierMatched = brandPromoDiscountMatcher.match(promoDetail.promoCollection.getHighestTier()),
                appliedPromoToken = promoDetail.appliedBrandPromo?.token?.toToken(),
                freeShippingMinimum = getFreeShippingMinimum(promoDetail.promoCollection.promos),
                promoCollection = promoDetail.promoCollection,
            )
        }
    }

    private fun shouldGenerateGuaranteedFreeShippingMessage(
        hasFreeShippingMessages: Boolean,
        faireFundedPromo: FaireFundedPromo?,
    ): Boolean {
        return !hasFreeShippingMessages && faireFundedPromo?.freeShipping != true
    }

    private fun maybeGetFaireSourceMessage(
        retailer: Retailer?,
        brand: Brand,
    ): InformationMessage? {
        val sessionData = sessionDataProvider.get()
        if (sessionData != null &&
            settings.get(sessionData, FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325)
        ) {
            return null
        }

        if (!faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(brand.fulfilledByFaireStatus!!)) {
            return null
        }
        val isRetailerActiveInsider = retailer?.hasActiveInsiderMembership() == true
        if (retailer == null || !faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailer)) {
            return null
        }

        val formattedFaireSourceOrderMinimum = moneyFormatter.format(
            money = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(),
            showCents = NONZERO,
        )

        val description = if (isRetailerActiveInsider) {
            stringTranslator.get("pdp.faire_source.banner.description")
        } else {
            null
        }

        return FaireSourceLabelProvider.generateFaireSourceLabel().copy(
            type = InformationMessage.Type.FAIRE_SOURCE_BANNER,
            style = Style.REGULAR,
            position = InformationMessage.Position.BOTTOM,
            title = stringTranslator.get("pdp.faire_source.banner.title", formattedFaireSourceOrderMinimum),
            titleColor = "735B21",
            text = description,
            textColor = "333333",
            backgroundColor = "F6F2E8",
            ctaText = stringTranslator.get("brand_view.promo.cta.see_details"),
            iconUrl = FAIRE_SOURCE_ICON_URL,
            helpLink = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).faireSourceAboutPage().toString(),
        )
    }

    private fun buildGuaranteedFreeShippingMessage(
        retailer: Retailer?,
        hasLowerTierBrandPromoFreeShipping: Boolean,
        brandGuaranteedFreeShippingThresholdAmount: FaireMoney?,
        shippingAddress: Address?,
    ): List<InformationMessage> {
        if (
            hasLowerTierBrandPromoFreeShipping
            || brandGuaranteedFreeShippingThresholdAmount == null
            || shippingAddress == null
        ) {
            return listOf()
        }

        val freeShippingThresholdInRetailerCurrency = moneyChanger.convert(
            money = brandGuaranteedFreeShippingThresholdAmount,
            currency = retailer?.currency?.toCurrencyUnit() ?: USD,
        )
        val formattedFreeShippingThresholdInRetailerCurrency = moneyFormatter.format(
            freeShippingThresholdInRetailerCurrency,
            showCents = NEVER,
        )
        val tooltip = stringTranslator.get(
            "brand_view.guaranteed_free_shipping_threshold_address",
            formattedFreeShippingThresholdInRetailerCurrency,
        )

        val shouldUseMobileText = if (retailer != null) {
            settings.get(
                sessionDataProvider.getOrThrow(),
                APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2,
            )
        } else {
            false
        }
        val textKey = if (shouldUseMobileText) {
            "pdp.mobile.guaranteed_free_shipping.title"
        } else {
            "pdp.guaranteed_free_shipping.title"
        }

        val informationMessage = InformationMessage(
            type = InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD,
            style = Style.REGULAR,
            text = stringTranslator.get(
                key = textKey,
                formattedFreeShippingThresholdInRetailerCurrency,
            ),
            tooltip = tooltip,
            tooltipTitle = stringTranslator.get(
                "brand_view.guaranteed_free_shipping_threshold.short_title",
                formattedFreeShippingThresholdInRetailerCurrency,
            ),
            textColor = "#333333",
        )

        return listOf(informationMessage)
    }

    private fun shouldShowFirstOrderFreeShippingMessage(
        retailer: Retailer?,
        isMobileApp: Boolean,
        validatedFreeShippingStatuses: List<FreeShippingStatus>,
    ): Boolean {
        if (retailer == null || isMobileApp) return false

        return validatedFreeShippingStatuses.any {
            it.reason == FreeShippingReason.FIRST_ORDER_FREE_SHIPPING
        }
    }

    private fun shouldShowFreeReturnsMessage(
        retailer: Retailer?,
        product: Product,
        brand: Brand,
        isMobileApp: Boolean,
    ): Boolean {
        // Products that must be customized are not refundable (the PDP says so), so free returns would contradict it.
        return !isMobileApp && retailer?.firstOrderAt == null
            && product.nonReturnableReason == null && brand.name != null
            && product.customizations.filterActive().none { it.required == true }
    }

    private class BrandPromoCollectionDetail(
        val promoCollection: BrandPromoCollection,
        val appliedBrandPromo: BrandPromo?,
    )
}
