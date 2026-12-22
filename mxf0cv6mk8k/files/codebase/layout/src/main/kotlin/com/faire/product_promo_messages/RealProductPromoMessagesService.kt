package com.faire.product_promo_messages

import com.faire.address.Country
import com.faire.brand.promos.BrandFundedPromoStringCalculator
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoDescriptions
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.BrandPromoStringCalculator.BrandPromoStringCalculatorRetailer
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PdpBrandPromoDescriptionFormatter
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.runIf
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.protos.filterActive
import com.faire.core.protos.getHighestTier
import com.faire.core.protos.hasActiveInsiderMembership
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.fbf.faire_source.FaireSourceLabelProvider.Companion.FAIRE_SOURCE_ICON_URL
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.exclusivity.LayoutExclusivityInfoTextResolver
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.layout.persistence.CartItemQueries
import com.faire.layout.persistence.DbProduct.Companion.getProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.product_page.PdpInfoHierarchyRedesignGate
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.layout.shipments.LayoutShipFromCountryResolver
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NEVER
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.pdp.PdpSetting.PDP_EXCLUSIVITY_SHIPPING_ROW_261022
import com.faire.persistence.Transactor
import com.faire.product_promo_messages.ProductMessageStyleResolver.REGULAR_COLOUR
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.promocodes.PromoCodeRetailer
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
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
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Retailer
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.restricted_products.CoreRetailerRestrictionDisclaimerGenerator
import com.faire.retailers.free_shipping.FirstOrderFreeShippingRule
import com.faire.retailers.insider.CoreInsiderBrandLabelBuilder
import com.faire.settings.FulfilledByFaireSetting.FAIRE_SOURCE_PRODUCT_PAGE_BANNER_CONDUCTOR_260325
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import com.faire.shipments.CoreShipmentSetting.APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2
import com.faire.shipments.FreeShippingService
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD

private const val MERINO_BACKGROUND_COLOUR = "f9f5f0"

private val VOLUME_PRICING_ICON_URL =
    "${FASTLY_CDN_BASE_URL}/9c6b695f448c84e60881ed3ecd0536877cb6d1013fd313d08df56fcd1d950579.png"

/**
 * Layout port of the monolith's `RealProductPromoMessagesService`.
 *
 * Two dependencies resolve differently here, both deliberate:
 *  - the active-cart read goes through [CartItemQueries] over Layout's replicated `cart_items` instead of
 *    `CartClient.fetchByToken`; multi-region Layout must not make a synchronous RPC to single-region Carts.
 *  - only [FirstOrderFreeShippingRule] is injected, not the whole `List<FreeShippingRule>` multibinding. This
 *    service reads exactly one reason out of the resulting statuses — `FIRST_ORDER_FREE_SHIPPING` — which only
 *    that rule emits, and the rule is a pure field check on the retailer. Binding the full set would require
 *    `CoreFreeShippingRulesModule` and every dependency the other rules pull in, none of which this service reads.
 *  - `brandHasActiveMarketPromo` reads [PromotionalEventCatalogBrandPromoCollectionCache] directly. The monolith
 *    routes through `BrandPromoCollectionService`, but this call site passes `retailer = null`, which short-circuits
 *    that service to the same cache lookup with no retailer filtering.
 */
@Singleton
internal class RealProductPromoMessagesService @Inject constructor(
    private val brandPromoCollectionFetcher: BrandPromoCollectionFetcher,
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val wireCache: WireCache,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
    private val userSessionCurrencyProvider: CoreUserSessionCurrencyProvider,
    private val appliedBrandPromoCalculator: AppliedBrandPromoCalculator,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val promotionalEventCatalogBrandPromoCollectionCache: PromotionalEventCatalogBrandPromoCollectionCache,
    private val settings: Settings,
    private val faireFundedPromoService: FaireFundedPromoService,
    private val importShipmentInfoGenerator: LayoutImportShipmentInfoGenerator,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val retailerRestrictionDisclaimerGenerator: CoreRetailerRestrictionDisclaimerGenerator,
    private val brandPromoDescriptions: BrandPromoDescriptions,
    private val brandFundedPromoStringCalculator: BrandFundedPromoStringCalculator,
    private val firstOrderFreeShippingRule: FirstOrderFreeShippingRule,
    private val faireDirectBenefitsFetcher: FaireDirectBenefitsFetcher,
    private val insiderBrandLabelBuilder: CoreInsiderBrandLabelBuilder,
    private val shippingRateCardFetcher: BrandShippingZoneFetcher,
    private val shippingAddressResolver: ShippingAddressResolver,
    private val moneyChanger: MoneyChanger,
    private val moneyFormatter: MoneyFormatter,
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val transactor: Transactor,
    private val shipFromCountryResolver: LayoutShipFromCountryResolver,
    private val freeShippingService: FreeShippingService,
    private val layoutExclusivityInfoTextResolver: LayoutExclusivityInfoTextResolver,
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
    private val freeShippingDecisions: ProductPageFreeShippingDecisions,
    private val universalTermsPromoMessageResolver: UniversalTermsPromoMessageResolver,
    private val pdpBrandPromoDescriptionFormatter: PdpBrandPromoDescriptionFormatter,
) : ProductPromoMessagesService {
    override fun getProductInfoTextMessages(
        retailer: Retailer?,
        productToken: Token<PRODUCT>,
        brand: Brand,
        brandMinimum: FaireMoney?,
    ): List<InformationMessage> {
        val product = wireCache.getProduct(productToken)
        val retailerCountry = Country.from(retailer?.defaultShippingAddress?.country)
        val brandToken = brand.token!!.toToken<BRAND>()
        val shipFromCountry = transactor.callReplicaReadOnly { session ->
            shipFromCountryResolver.getShipFromCountry(session, brandToken) ?: Country.USA
        }

        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true

        val promoCodeRetailer = retailer?.let { PromoCodeRetailer.fromRetailer(it) }
        val freeShippingStatuses = promoCodeRetailer?.let { validationRetailer ->
            listOfNotNull(firstOrderFreeShippingRule.validate(validationRetailer))
        } ?: listOf()

        val firstOrderPromoMessage = retailer?.let {
            getFirstOrderBenefitPromoMessage(it, product, brand, isMobileApp, freeShippingStatuses)
        }
        val exclusivityPromoMessage = layoutExclusivityInfoTextResolver.resolve(retailer, brand)?.message
        val freeShippingMessages = importShipmentInfoGenerator.getShippingAndDutiesMessages(
            retailer = retailer,
            brand = brand,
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
        includeBrandPromoModalInfo: Boolean,
    ): ProductPromoMessagesAssembly {
        val product = wireCache.getProduct(productToken)
        val brandToken = brand.token!!.toToken<BRAND>()

        val promoCodeRetailer = retailer?.let { PromoCodeRetailer.fromRetailer(it) }
        val freeShippingStatuses = promoCodeRetailer?.let { validationRetailer ->
            listOfNotNull(firstOrderFreeShippingRule.validate(validationRetailer))
        } ?: listOf()

        val faireFundedPromo = retailer?.let {
            faireFundedPromoService.getFaireFundedPromosForCurrentSession(setOf(brandToken))[brandToken]
        }
        val isMobileApp = requestInformationProvider.getIfInScope()?.isMobileApp == true

        val hasFirstOrderPromoMessage = shouldShowFirstOrderFreeShippingMessage(
            retailer = retailer,
            isMobileApp = isMobileApp,
            validatedFreeShippingStatuses = freeShippingStatuses,
        ) ||
            shouldShowFreeReturnsMessage(retailer, product, brand, isMobileApp)

        val exclusivity = layoutExclusivityInfoTextResolver.resolve(retailer, brand)
        val exclusivityPromoMessage = exclusivity?.message

        val hasFaireDirect = retailer?.token?.toToken<RETAILER>()?.let { fdRetailerToken ->
            faireDirectBenefitsFetcher.hasFaireDirectFreeShippingWithBrands(
                brandTokens = setOf(brandToken),
                retailerToken = fdRetailerToken,
            )[brandToken]
        } ?: false
        val insiderInformationPromoMessage = retailer?.let { messagingRetailer ->
            insiderBrandLabelBuilder.buildPdpInsiderBanner(
                retailer = messagingRetailer,
                brand = brand,
                brandMinimum = brandMinimum,
                hasFaireDirect = hasFaireDirect,
                hasFirstOrderBenefit = hasFirstOrderPromoMessage,
                hasExclusivityPromoMessage = exclusivityPromoMessage != null,
                isFaireSourceBrand = faireFulfillmentEligibilityChecker.isFaireSourceBrandForRetailer(
                    brand = brand,
                    retailer = messagingRetailer,
                ),
            )?.let { banner ->
                freeShippingDecisions.insiderMessageAfterDedup(messagingRetailer, brand, banner)
            }
        }

        val faireSourcePromoMessage = maybeGetFaireSourceMessage(
            retailer = retailer,
            brand = brand,
        )

        if (suppressBannersUnderAboveTheFoldRedesign && isAboveTheFoldRedesignEnabled()) {
            return ProductPromoMessagesAssembly(
                messages = listOfNotNull(insiderInformationPromoMessage, faireSourcePromoMessage),
                exclusivity = exclusivity,
            )
        }

        val freeShippingMessages = importShipmentInfoGenerator.getShippingAndDutiesMessages(
            retailer = retailer,
            brand = brand,
            isGeneratingInfoText = false,
        )

        val effectiveFreeShippingMessages = freeShippingDecisions.visibleShippingAndDutiesMessages(
            shippingAndDutiesMessages = freeShippingMessages,
            insiderBannerStyle = insiderInformationPromoMessage?.style,
        )
        val brandPromoDetails = getBrandPromoDetails(retailer, brand, product)
        val hideGuaranteedFreeShipping = freeShippingDecisions.shouldHideGuaranteedFreeShipping(
            retailer = retailer,
            brand = brand,
            hasInsiderPdpBanner = insiderInformationPromoMessage != null,
        )
        val shouldGenerateGuaranteedFreeShippingMessage = freeShippingDecisions.shouldGenerateGuaranteedFreeShippingMessage(
            hasFreeShippingMessages = effectiveFreeShippingMessages.any { it.type != INSIDER_UPSELL },
            faireFundedPromo = faireFundedPromo,
            hideGuaranteedFreeShipping = hideGuaranteedFreeShipping,
        )
        val guaranteedFreeShippingMessage = if (shouldGenerateGuaranteedFreeShippingMessage) {
            val retailerGuaranteedShippingAddress = retailer?.let { shippingAddressResolver.resolveAddress(it) }
            val brandGuaranteedFreeShippingThresholdAmount = retailerGuaranteedShippingAddress?.let { shippingAddress ->
                shippingRateCardFetcher.getGuaranteedFreeShippingZoneMinAmount(
                    brandToken = brandToken,
                    shippingAddress = shippingAddress,
                )
            }
            val guaranteedFreeShippingThresholdToShow = freeShippingDecisions.guaranteedFreeShippingThresholdToShow(
                guaranteedFreeShippingThreshold = brandGuaranteedFreeShippingThresholdAmount,
                brandPromoFreeShippingMinimums = brandPromoDetails.mapNotNull { it.freeShippingMinimum },
            )
            buildGuaranteedFreeShippingMessage(
                retailer = retailer,
                guaranteedFreeShippingThresholdToShow = guaranteedFreeShippingThresholdToShow,
                shippingAddress = retailerGuaranteedShippingAddress,
            )
        } else {
            listOf()
        }

        val hideFreeShippingInBrandPromos = BrandPromoFreeShippingSuppressionGate.shouldHide(
            hideBrandPromoFreeShippingRequested = hideBrandPromoFreeShipping,
            hasEffectiveFreeShippingMessages = effectiveFreeShippingMessages.isNotEmpty(),
            hasGuaranteedFreeShippingMessage = guaranteedFreeShippingMessage.isNotEmpty(),
            retailer = retailer,
            brand = brand,
            insiderBanner = insiderInformationPromoMessage,
            freeShippingService = freeShippingService,
        )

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
            brand = brand,
            brandMinimum = brandMinimum,
            isMobileApp = isMobileApp,
        )

        // order of messages that PDP should display in
        val productPromoMessages = listOfNotNull(
            volumePricingPromoMessage,
            insiderInformationPromoMessage,
            faireSourcePromoMessage,
            exclusivityPromoMessage.takeIf { isMobileApp && !isExclusivityShippingRowEnabled() },
        ) +
            brandPromotionMessages +
            guaranteedFreeShippingMessage +
            effectiveFreeShippingMessages +
            listOfNotNull(universalTermsPromoMessage)

        return ProductPromoMessagesAssembly(
            messages = productPromoMessages,
            brandPromoModalInfo = brandPromoModalInfo,
            exclusivity = exclusivity,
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
        product: LayoutProduct,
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
        val messageStyle = ProductMessageStyleResolver.resolveProductMessageStyle(
            brandHasActiveMarketPromo,
            promotionalEvent,
        )
        val promoType = if (brandHasActiveMarketPromo) {
            MARKET_PROMO
        } else {
            BRAND_PROMO
        }

        val brandPromosWithUpdatedShipping = brandPromoDetails.runIf(hideFreeShipping) {
            map { details ->
                val maxPromoWithUpdatedShipping = details.maxPromoTierMatched.copy(
                    freeShipping = false,
                    brandToken = null,
                )
                details.copy(maxPromoTierMatched = maxPromoWithUpdatedShipping)
            }
        }
        val faireFundedPromoWithUpdatedShipping = faireFundedPromo?.runIf(hideFreeShipping) {
            copy(freeShipping = false)
        }

        val promoDescription = brandPromoDescriptions.getDescriptionWithAppliedPromo(
            retailer = retailer?.let {
                BrandPromoDescriptions.BrandPromoDescriptionsRetailer(
                    token = it.token!!.toToken(),
                    country = Country.from(it.country),
                    lastOrderAt = it.lastOrderAt,
                )
            },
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

    private fun brandHasActiveMarketPromo(
        brandToken: Token<BRAND>,
        promotionalEvent: NullablePromotionalEvent.PromotionalEvent?,
    ): Boolean {
        val activeMarketEvent = ProductMessageStyleResolver.isActiveMarketEvent(promotionalEvent)
        val brandHasMarketPromo by lazy {
            val promotionalEventType = promotionalEvent?.type
            promotionalEventType != null &&
                promotionalEventCatalogBrandPromoCollectionCache.getForBrand(
                    brandToken = brandToken,
                    promotionalEventType = promotionalEventType,
                ) != null
        }

        return activeMarketEvent && brandHasMarketPromo
    }

    private fun getBrandPromoDetails(
        retailer: Retailer?,
        brand: Brand,
        product: LayoutProduct,
    ): List<BrandPromoDescriptions.BrandPromoDetails> {
        val promoCollections = brandPromoCollectionFetcher.getExposedEligiblePromotionsForBrandAndRetailer(
            brandToken = product.brandToken!!.toToken(),
            retailerToken = retailer?.token?.toToken(),
        )

        val retailerToken = retailer?.token?.toToken<RETAILER>()
        val productToken = product.token!!.toToken<PRODUCT>()
        val (cartItems, orderabilityCounts) = transactor.callReplicaReadOnly { session ->
            val items = if (retailerToken != null && retailer.activeCartToken != null) {
                CartItemQueries.cartItemPromoDetailsForBrand(
                    session = session,
                    cartToken = retailer.activeCartToken!!.toToken(),
                    brandToken = brand.token!!.toToken(),
                )
            } else {
                null
            }
            items to ProductsQueries.getOrderabilityCounts(session, productToken)
        }

        // find applied brand promos
        val brandPromoCollectionDetails = if (cartItems == null) {
            promoCollections.map { BrandPromoCollectionDetail(it, appliedBrandPromo = null) }
        } else {
            val cartRetailer = retailer!!
            val currency = userSessionCurrencyProvider.get()
            val totals by lazy(LazyThreadSafetyMode.NONE) {
                val (availableItems, productsByToken) = loadAvailableCartItems(cartItems)
                appliedBrandPromoCalculator.calculateBrandCartTotals(
                    retailer = cartRetailer,
                    brand = brand,
                    cartItems = availableItems,
                    productsByToken = productsByToken,
                    currency = currency,
                )
            }
            promoCollections.mapNotNull { promoCollection ->
                val filteredPromos = OrderabilityPromoFilter.filterForOrderability(promoCollection.promos, orderabilityCounts)

                if (filteredPromos.isEmpty()) return@mapNotNull null
                val filteredPromoCollection = promoCollection.copy(promos = filteredPromos)

                val appliedPromo = appliedBrandPromoCalculator.selectAppliedBrandPromo(
                    retailerToken = cartRetailer.token!!.toToken(),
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
                freeShippingMinimum = freeShippingDecisions.freeShippingMinimum(promoDetail.promoCollection.promos),
                promoCollection = promoDetail.promoCollection,
            )
        }
    }

    private fun loadAvailableCartItems(
        cartItems: List<CartItemPromoDetail>,
    ): Pair<List<CartItemPromoDetail>, Map<Token<PRODUCT>, LayoutProduct>> {
        val prepackTokens = cartItems.mapNotNullToSet { it.prepackToken }
        val prepackItemsByToken = if (prepackTokens.isEmpty()) {
            mapOf()
        } else {
            transactor.callReplicaReadOnly { session ->
                CartItemQueries.findPublishedItemsByPrepackTokens(session, prepackTokens)
            }
        }
        val productsByToken = wireCache.getProductsByTokens(cartItems.map { it.productToken })
        val inventoryKeys = cartItems.mapToSet { OptionInventoryKey(it.productToken, it.productOptionToken) } +
            prepackItemsByToken.values.flatten().map { OptionInventoryKey(it.productToken, it.productOptionToken) }
        val availableUnitsByOptionToken = productOptionAvailableInventoryFetcher.getAvailableUnits(inventoryKeys)
            .mapKeys { it.key.optionToken }
        val availableItems = CartItemAvailabilityFilter.availableItems(
            cartItems = cartItems,
            productsByToken = productsByToken,
            availableUnitsByOptionToken = availableUnitsByOptionToken,
            prepackItemsByToken = prepackItemsByToken,
        )
        return Pair(availableItems, productsByToken)
    }

    /**
     * Reuses the layout-migrating gate rather than reading the setting directly, so this port and the PDP
     * producers ported alongside it cannot drift onto different halves of the same experiment.
     */
    private fun isAboveTheFoldRedesignEnabled(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return PdpInfoHierarchyRedesignGate.isAboveTheFoldEnabled(settings, retailerSessionData)
    }

    private fun isExclusivityShippingRowEnabled(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, PDP_EXCLUSIVITY_SHIPPING_ROW_261022)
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
        guaranteedFreeShippingThresholdToShow: FaireMoney?,
        shippingAddress: Address?,
    ): List<InformationMessage> {
        if (guaranteedFreeShippingThresholdToShow == null || shippingAddress == null) {
            return listOf()
        }

        val freeShippingThresholdInRetailerCurrency = moneyChanger.convert(
            money = guaranteedFreeShippingThresholdToShow,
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
        product: LayoutProduct,
        brand: Brand,
        isMobileApp: Boolean,
    ): Boolean {
        // Products that must be customized are not refundable (the PDP says so), so free returns would contradict it.
        return !isMobileApp && retailer?.firstOrderAt == null &&
            product.nonReturnableReason == null && brand.name != null &&
            product.customizations.filterActive().none { it.required == true }
    }

    private class BrandPromoCollectionDetail(
        val promoCollection: BrandPromoCollection,
        val appliedBrandPromo: BrandPromo?,
    )
}
