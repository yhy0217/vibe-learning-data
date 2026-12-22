package com.faire.carts.producers

import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.TieredBrandPromoSelector
import com.faire.brand.promos.TieredBrandPromoSelector.AppliedBrandPromoAndSelectionSubtotalUSD
import com.faire.brand.promos.excludesPreordersFromDiscount
import com.faire.carts.AllCartDisclaimers
import com.faire.carts.BrandCartCollaborator
import com.faire.carts.CartSetting.HIGH_RETURNER_CART_VOLUME_OVERFLOW_CENTS
import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.actions.PromoHighlighter
import com.faire.carts.client.BrandCartCollaboratorLoader
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.ShowVerticalImagery
import com.faire.carts.producers.qualifiers.SupportsGuaranteedShipping
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.FreeShippingThresholdInformationMessageGenerator
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.computeDiscountAmount
import com.faire.core.money.moneyOf
import com.faire.core.protos.strictSingleBrandFundedShopwidePromoOrNull
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.LeadTimeBounds
import com.faire.product.ProductLeadTimeBoundsResolver
import com.faire.proto.badges.PromoLabel
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartPromo
import com.faire.proto.carts.BrandCartPromoStatusEnum
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.State.BLOCKED_EXCLUSIVITY
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS
import com.faire.proto.carts.BrandCartV2.State.REGION_RESTRICTED
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.ProductShipAvailability.ONLY_IMMEDIATE_PRODUCTS
import com.faire.proto.data.CartCollaborator
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.GuaranteedShippingExplanation
import com.faire.proto.data.InformationMessage
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.BrandVolumeDiscountInfo
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.settings.Settings
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost_prediction.GmvUntilThresholdResult
import com.faire.shipments.cost_prediction.ShippingCostEstimateResponse
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandCartV2Producer @Inject internal constructor(
    private val settings: Settings,
    private val promoHighlighter: PromoHighlighter,
    private val moneyChanger: MoneyChanger,
    private val freeShippingThresholdInformationMessageGenerator: FreeShippingThresholdInformationMessageGenerator,
    private val tieredBrandPromoSelector: TieredBrandPromoSelector,
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val shippingTimeRangeEstimator: ShippingTimeRangeEstimator,
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
    private val stringTranslator: StringTranslator,
    private val dateFormatter: DateFormatter,
    private val moneyFormatter: MoneyFormatter,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val brandPromoDiscountMatcher: BrandPromoDiscountMatcher,
    private val brandCartPromoDescriptionBuilder: BrandCartPromoDescriptionBuilder,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val partialCheckoutMessageFactory: PartialCheckoutMessageFactory,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        cartRetailer: CartRetailer,
        brandCarts: List<BrandCart>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        cartProductLeadTimes: Map<Token<PRODUCT>, LeadTimeBounds>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        partitionedCartItemsV2: PartitionedCartItemsV2,
        brandPromoCollectionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        freeShippingStatusesByBrand: Map<Token<BRAND>, List<FreeShippingStatus>>,
        faireFundedPromosByBrandToken: Map<Token<BRAND>, FaireFundedPromo>,
        brandCartReviewsByBrandToken: Map<Token<BRAND_CART>, BrandCartV2.BrandCartReview>,
        brandCartCollaboratorsByBrandToken: Map<Token<BRAND_CART>, List<BrandCartCollaborator>>,
        augmentedCartCollaboratorsByBrandCartToken: Map<Token<BRAND_CART>, List<CartCollaborator>>,
        @SupportsGuaranteedShipping supportsGuaranteedShippingByBrandToken: Map<Token<BRAND>, Boolean>,
        brandVolumeDiscountInfoByBrandToken: Map<Token<BRAND>, BrandVolumeDiscountInfo?>,
        @ShowVerticalImagery shouldShowVerticalImageryByBrandToken: Map<Token<BRAND>, Boolean>,
        disclaimersByBrandToken: Map<Token<BRAND>, AllCartDisclaimers>,
        guaranteedShippingCosts: ShippingCostEstimateResponse,
        insiderBenefitsByBrandToken: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingReasonsByBrandToken: Map<Token<BRAND>, FreeShippingReason>,
        @CurrentUser userSessionCurrency: CurrencyUnit,
        shipmentGroupsByBrandToken: Map<Token<BRAND>, List<ShipmentGroup>>,
        minimumFieldsByBrandToken: Map<Token<BRAND>, BrandCartMinimumFields>,
        promoStatusByBrandToken: Map<Token<BRAND>, CartPromoStatus>,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
        retailerShipToAddress: ResolvedRetailerShipToAddress,
    ): List<BrandCartV2> {
        val activeCartItemsByBrandToken = partitionedCartItemsV2.active.values
            .groupBy { it.brandToken!!.toToken<BRAND>() }
        val savedForLaterCartItemsByBrandToken = partitionedCartItemsV2.savedForLater.values
            .groupBy { it.brandToken!!.toToken<BRAND>() }
        val removedCartItemsByBrandToken = partitionedCartItemsV2.removed.values
            .groupBy { it.brandToken!!.toToken<BRAND>() }
        val showMarketplaceEducation = cartRetailer.firstOrderAt == null

        val freeShippingThresholdByBrand = guaranteedShippingCosts
            .shippingCostExplanation?.shipmentExplanations?.associate { shipmentExplanation ->
                shipmentExplanation.brandToken?.toToken<BRAND>() to
                    shipmentExplanation.guaranteedShippingExplanation?.gmvUntilFreeShippingExplanation
            } ?: mapOf()

        val hasFreeShippingByBrandToken = freeShippingStatusesByBrand.mapValues { tokenToFreeShippingStatuses ->
            tokenToFreeShippingStatuses.value.isNotEmpty()
        }

        val isIos = requestInformationProvider.getIfInScope()?.isIosApp == true
        return brandCarts
            .map { brandCart ->
                val brandToken = brandCart.brandToken!!.toToken<BRAND>()
                val brand = cartBrands.getValue(brandToken)
                val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
                val activeCartItems = activeCartItemsByBrandToken[brandToken] ?: listOf()

                val leadTimeBounds = ProductLeadTimeBoundsResolver.resolveEffectiveBoundsForItems(
                    brandLowerBoundLeadTimeDays = brand.lowerBoundLeadTimeDays,
                    brandUpperBoundLeadTimeDays = brand.upperBoundLeadTimeDays,
                    productOverrides = activeCartItems.map { item ->
                        val productToken = item.productToken?.toToken<PRODUCT>()
                        productToken?.let { cartProductLeadTimes[it] }
                            ?: LeadTimeBounds(lowerBoundLeadTimeDays = null, upperBoundLeadTimeDays = null)
                    },
                )

                val freeShippingThresholdByBrandShippingWindow = guaranteedShippingCosts
                    .brandShippingWindowToGmvUntilThresholdResult
                    .filterKeys {
                        it.brandToken == brandToken
                    }

                createBrandCartV2(
                    brand = brand,
                    leadTimeBounds = leadTimeBounds,
                    brandStats = brandStatsByBrandToken.getValue(brandToken),
                    brandCart = brandCart,
                    activeCartItems = activeCartItems,
                    savedForLaterCartItems = savedForLaterCartItemsByBrandToken[brandToken] ?: listOf(),
                    removedCartItems = removedCartItemsByBrandToken[brandToken] ?: listOf(),
                    retailer = cartRetailer,
                    retailerShipToAddress = retailerShipToAddress,
                    brandPromoCollections = brandPromoCollectionsByBrandToken[brandToken] ?: listOf(),
                    hasFreeShipping = hasFreeShippingByBrandToken[brandToken] ?: false,
                    faireFundedPromo = faireFundedPromosByBrandToken[brandToken],
                    applicableBenefitsByBrand = insiderBenefitsByBrandToken,
                    showMarketplaceEducation = showMarketplaceEducation,
                    brandCartReview = brandCartReviewsByBrandToken[brandCartToken],
                    brandCartCollaborators = brandCartCollaboratorsByBrandToken[brandCartToken],
                    augmentedCartCollaborators = augmentedCartCollaboratorsByBrandCartToken[brandCartToken] ?: listOf(),
                    supportsGuaranteedShippingByBrandToken = supportsGuaranteedShippingByBrandToken,
                    brandVolumeDiscountInfo = brandVolumeDiscountInfoByBrandToken[brandToken],
                    shouldShowVerticalImagery = shouldShowVerticalImageryByBrandToken[brandToken] ?: false,
                    gmvUntilFreeShippingThreshold = freeShippingThresholdByBrand[brandToken],
                    freeShippingThresholdByShippingWindow = freeShippingThresholdByBrandShippingWindow,
                    disclaimers = disclaimersByBrandToken.getValue(brandToken),
                    freeShippingReason = freeShippingReasonsByBrandToken[brandToken],
                    currency = userSessionCurrency,
                    sessionData = sessionData,
                    shipmentGroups = shipmentGroupsByBrandToken[brandToken] ?: listOf(),
                    minimumFields = minimumFieldsByBrandToken.getValue(brandToken),
                    cartPromoStatus = promoStatusByBrandToken[brandToken],
                    isIos = isIos,
                    isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
                )
            }
            .let { promoHighlighter.highlight(it) }
    }

    private fun createBrandCartV2(
        brand: CartBrand,
        leadTimeBounds: LeadTimeBounds,
        brandStats: BrandStats,
        brandCart: BrandCart,
        activeCartItems: List<CartItemV2>,
        savedForLaterCartItems: List<CartItemV2>,
        removedCartItems: List<CartItemV2>,
        retailer: CartRetailer,
        retailerShipToAddress: ResolvedRetailerShipToAddress,
        brandPromoCollections: Collection<BrandPromoCollection>,
        hasFreeShipping: Boolean,
        faireFundedPromo: FaireFundedPromo?,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        showMarketplaceEducation: Boolean,
        brandCartReview: BrandCartV2.BrandCartReview?,
        brandCartCollaborators: List<BrandCartCollaborator>?,
        augmentedCartCollaborators: List<CartCollaborator>,
        @SupportsGuaranteedShipping supportsGuaranteedShippingByBrandToken: Map<Token<BRAND>, Boolean>,
        brandVolumeDiscountInfo: BrandVolumeDiscountInfo?,
        shouldShowVerticalImagery: Boolean,
        gmvUntilFreeShippingThreshold: GuaranteedShippingExplanation.GMVUntilFreeShippingExplanation?,
        freeShippingThresholdByShippingWindow: Map<BrandAndShippingWindow, GmvUntilThresholdResult>,
        disclaimers: AllCartDisclaimers,
        freeShippingReason: FreeShippingReason?,
        currency: CurrencyUnit,
        sessionData: SessionData,
        shipmentGroups: List<ShipmentGroup>,
        minimumFields: BrandCartMinimumFields,
        cartPromoStatus: CartPromoStatus?,
        isIos: Boolean,
        isFaireSourceEligibleRetailer: Boolean,
    ): BrandCartV2 {
        val requestedShipDate = brandCart.requestedShipDate
        val retailerToken = retailer.token
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)!!
        val promoStatus = cartPromoStatus?.status?.toProto() ?: BrandCartPromoStatusEnum.PromoStatus.NONE

        val insiderWinsFreeShipping = freeShippingReason != null

        val promoDescription = brandCartPromoDescriptionBuilder.build(
            retailer = retailer,
            retailerSessionData = retailerSessionData,
            promoCollections = brandPromoCollections,
            faireFundedPromo = faireFundedPromo,
            brandStats = brandStats,
            hasFreeShipping = hasFreeShipping,
            hasInsiderFreeShipping = insiderWinsFreeShipping,
            cartPromoStatus = cartPromoStatus,
        )

        val promoSelectionItemTotal = brandStats.promoSelectionItemTotal()
        val promoSelectionAvailableToShipTotal = brandStats.promoSelectionAvailableToShipTotal()

        val appliedPromoAndSelectionSubTotals = getAppliedPromoAndSelectionSubtotalUSD(
            retailer = retailer,
            brandPromoCollections = brandPromoCollections,
            cartItemsAvailableToShipTotal = promoSelectionAvailableToShipTotal,
            cartItemsTotal = promoSelectionItemTotal,
        )

        // brandPromo is deprecated. For backwards compatibility we return a single brand-funded shopwide promo if applied
        val appliedCatalogBrandPromoCollection = brandPromoCollections.strictSingleBrandFundedShopwidePromoOrNull()
        val appliedCatalogPromoAndSelectionSubTotal = appliedCatalogBrandPromoCollection?.let { brandPromoCollection ->
            getAppliedPromoAndSelectionSubtotalUSD(
                retailer = retailer,
                brandPromoCollections = listOf(brandPromoCollection),
                cartItemsAvailableToShipTotal = promoSelectionAvailableToShipTotal,
                cartItemsTotal = promoSelectionItemTotal,
            ).singleOrNull()
        }

        val promoForOnlyImmediateShipProducts = appliedCatalogPromoAndSelectionSubTotal?.appliedBrandPromo != null
            && appliedCatalogBrandPromoCollection.productShipAvailability == ONLY_IMMEDIATE_PRODUCTS

        val featuredSubtotal = minimumFields.featuredSubtotal

        val hasOrderedFromBrand = !retailerOrderedBrandsCache.isFirstOrderForBrand(
            retailerToken = retailerToken,
            lastOrderAt = retailer.lastOrderAt,
            brandToken = brand.token,
        )
        val isAboveFirstOrderMinimumThreshold = if (!hasOrderedFromBrand) {
            if (featuredSubtotal.amountCents == null || brandStats.minimumAmount.amountCents == null) {
                null
            } else {
                val deltaFromMinimum = featuredSubtotal.amountCents!! - brandStats.minimumAmount.amountCents!!
                val overflowCents = settings.get(HIGH_RETURNER_CART_VOLUME_OVERFLOW_CENTS)
                deltaFromMinimum > overflowCents
            }
        } else {
            null
        }
        val shippingTimeRangeEstimate = shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
            address1 = brand.shipsFromAddress,
            address2 = retailerShipToAddress.value,
            retailerToken = retailerToken,
        )

        val brandTaxInformation = brand.toBrandTaxInformation()

        val formattedDateRanges =
            formatEstimatedDateRanges(requestedShipDate, brand, leadTimeBounds, retailer, retailerShipToAddress)

        val isInternational = retailer.toRetailerTaxInformation().taxableCountry != brandTaxInformation.taxableCountry
        val supportsGuaranteedShipping = supportsGuaranteedShippingByBrandToken.getValue(brand.token)

        val volumeBasedDiscountTier = if (brandVolumeDiscountInfo != null) {
            volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(
                brandVolumeDiscountInfo = brandVolumeDiscountInfo,
                currentOrderVolume = 0L,
            )
        } else {
            VolumeBasedDiscountTierEnum.NONE
        }

        val promoLabel = getPromoLabel(volumeBasedDiscountTier)

        val volumeBasedDiscountInfoMessage = getVolumeBasedDiscountInfoMessage(
            brandVolumeDiscountInfo = brandVolumeDiscountInfo,
            currentEffectiveTier = volumeBasedDiscountTier,
            cartTotal = featuredSubtotal,
        )

        // TODO (quinn): Clean this up once iOS is safely handling these new states on all available versions.
        val brandCartState = if (
            isIos &&
            brandStats.brandState in setOf(REGION_RESTRICTED, PLATFORM_RESTRICTED, PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS)
        ) {
            BLOCKED_EXCLUSIVITY
        } else {
            brandStats.brandState
        }

        val hasNonReturnableItems = activeCartItems.any { it.nonReturnableReason != null }
        val statusBadge = if (
            brandCart.fulfilledByFaireBenefitsType == FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS &&
            isFaireSourceEligibleRetailer
        ) {
            FaireSourceLabelProvider.generateFaireSourceLabel()
        } else {
            null
        }

        // The checkout ship-date floor is derived from the upper bound (getLeadTimeDays reads upper_bound first), so
        // hasLeadTimeOverride is true only when the override pushes the upper bound later than the brand default.
        val brandUpperBoundLeadTimeDays = brand.upperBoundLeadTimeDays
        val resolvedUpperBoundLeadTimeDays = leadTimeBounds.upperBoundLeadTimeDays
        val hasLeadTimeOverride = resolvedUpperBoundLeadTimeDays != null &&
            brandUpperBoundLeadTimeDays != null &&
            resolvedUpperBoundLeadTimeDays > brandUpperBoundLeadTimeDays

        val brandCartV2 = BrandCartV2(
            token = brandCart.token,
            brandToken = brand.token.id,
            brandName = brand.name,
            profileImage = brand.profileImage,
            state = brandCartState,
            total = minimumFields.total,
            availableToShipTotal = brandStats.availableToShipTotal,
            amountOverMaximum = brandStats.amountOverMaximum,
            amountBelowMinimum = minimumFields.amountBelowMinimum,
            minimumOrderAmount = brandStats.minimumAmount,
            maximumOrderAmount = brandStats.maximumAmount,
            cartItems = activeCartItems.associateBy { it.token!! },
            removedCartItems = removedCartItems.associateBy { it.token!! },
            savedCartItems = savedForLaterCartItems.associateBy { it.token!! },
            promoDescription = promoDescription,
            brandPromo = buildBrandCartPromo(appliedCatalogPromoAndSelectionSubTotal, currency),
            brandPromos = appliedPromoAndSelectionSubTotals.mapNotNull { buildBrandCartPromo(it, currency) },
            disclaimers = disclaimers.fullCartDisclaimers,
            checkoutDisclaimers = disclaimers.checkoutDisclaimers,
            leadTimeDays = brand.leadTimeDays,
            upperBoundLeadTimeDays = leadTimeBounds.upperBoundLeadTimeDays,
            lowerBoundLeadTimeDays = leadTimeBounds.lowerBoundLeadTimeDays,
            hasLeadTimeOverride = hasLeadTimeOverride,
            hasImprovedCustomizations = true,
            estimatedShipDateFormatted = formattedDateRanges.estimatedShipDateRange,
            estimatedGetByDateRangeFormatted = formattedDateRanges.estimatedGetByDateRange,
            shippingTimeLowerBoundDays = shippingTimeRangeEstimate.lowerBoundDays.toLong(),
            shippingTimeUpperBoundDays = shippingTimeRangeEstimate.upperBoundDays.toLong(),
            vacationStartDate = brand.vacationStartDate?.millis,
            vacationEndDate = brand.vacationEndDate?.millis,
            hasNonReturnableItems = hasNonReturnableItems,
            isInternational = isInternational,
            hasOrderedFromBrand = hasOrderedFromBrand,
            promoForOnlyImmediateShipProducts = promoForOnlyImmediateShipProducts,
            allowsScheduledOrders = brand.allowsScheduledOrders,
            isAboveFirstOrderMinimumThreshold = isAboveFirstOrderMinimumThreshold,
            hasPreorders = brandCart.items.any { it.preordered == true },
            savedForLater = brandCart.state == BrandCart.State.SAVED_FOR_LATER,
            freeNudgeState = getFreeNudgeState(
                showMarketplaceEducation = showMarketplaceEducation,
                hasNonReturnableItems = hasNonReturnableItems,
                hasOrderedFromBrand = hasOrderedFromBrand,
            ),
            requestedShipDate = requestedShipDate,
            shipmentGroups = shipmentGroups,
            featuredShipmentGroupIdentifier = minimumFields.featuredShipmentGroupIdentifier,
            partialCheckoutMessage = partialCheckoutMessageFactory.create(shipmentGroups),
            basedIn = brand.basedIn?.name,
            // backend currently enforces null instead of false in `BrandTopShopFilterTest` so keep the behavior
            // to be safe
            isTopShop = if (brand.isCurrentlyTopShop) true else null,
            reviewInfo = brandCartReview,
            collaborationInfo = BrandCartCollaboratorLoader.createCollaborationInfo(brandCartCollaborators),
            collaborators = augmentedCartCollaborators,
            lastUpdatedByRetailerAt = brandCart.lastUpdatedByRetailerAt,
            lastItemAddedAt = brandCart.lastItemAddedAt,
            cartItemsTooltips = generateCartItemTooltips(
                brandCart,
                appliedCatalogPromoAndSelectionSubTotal?.appliedBrandPromo,
            ),
            supportsGuaranteedShipping = supportsGuaranteedShipping,
            promoLabel = promoLabel,
            hasVolumePricing = volumeBasedDiscountTier != VolumeBasedDiscountTierEnum.NONE,
            volumePricingInformationMessage = volumeBasedDiscountInfoMessage,
            shouldShowVerticalImagery = shouldShowVerticalImagery,
            freeShippingReason = freeShippingReason,
            insiderBenefits = null, // benefits and label populated in the AugmentedBrandCartV2Producer
            insiderLabel = null,
            fulfilledByFaireBenefitsType = brandCart.fulfilledByFaireBenefitsType,
            hasFulfilledByFaireBenefits =
            brandCart.fulfilledByFaireBenefitsType == FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
            statusBadge = statusBadge,
            promoStatus = promoStatus,
        )

        return freeShippingThresholdInformationMessageGenerator.applyCartInformationMessage(
            brandCartV2 = brandCartV2,
            brandPromoCollections = brandPromoCollections,
            faireFundedPromo = faireFundedPromo,
            applicableBenefitsByBrand = applicableBenefitsByBrand,
            freeShippingThresholdByShippingWindow = freeShippingThresholdByShippingWindow,
            gmvUntilFreeShippingThreshold = gmvUntilFreeShippingThreshold,
            useCombinedShipmentWindows = settings.get(retailer.token, ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103),
        )
    }

    private fun formatEstimatedDateRanges(
        requestedShipDate: Long?,
        brand: CartBrand,
        leadTimeBounds: LeadTimeBounds,
        retailer: CartRetailer,
        retailerShipToAddress: ResolvedRetailerShipToAddress,
    ): EstimatedDateRanges {
        // If a requested ship date is given, we use that for our "Est. Delivery" dates on the clients, otherwise we
        // default to the resolved lower/upper bound lead time days, which is max(brand, per-product overrides)
        val dateRange = if (requestedShipDate != null) {
            dateTimeFormat(DateTimes.fromMillis(requestedShipDate))
        } else {
            shippingTimeRangeEstimator.getDeliveryWindow(
                lowerBoundLeadTimeDays = leadTimeBounds.lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = leadTimeBounds.upperBoundLeadTimeDays,
                leadTimeDays = brand.leadTimeDays,
                shipsFrom = brand.shipsFromAddress,
                shipsTo = retailerShipToAddress.value,
                retailerToken = retailer.token,
            )
        }

        val estimatedGetByDateRangeFormatted = dateRange?.let {
            stringTranslator.get("cart.est_delivery.short", dateRange)
        }
        val estimatedShipDateRangeFormatted = dateRange?.let {
            stringTranslator.get("cart.est_delivery.short.mobile", dateRange)
        }

        return EstimatedDateRanges(estimatedGetByDateRangeFormatted, estimatedShipDateRangeFormatted)
    }

    private fun getVolumeBasedDiscountInfoMessage(
        brandVolumeDiscountInfo: BrandVolumeDiscountInfo?,
        currentEffectiveTier: VolumeBasedDiscountTierEnum,
        cartTotal: FaireMoney,
    ): InformationMessage? {
        val cartTierInteractionData = volumeBasedDiscountService.getCartNextThresholdInteraction(
            brandVolumeDiscountInfo = brandVolumeDiscountInfo,
            currentEffectiveTier = currentEffectiveTier,
            cartTotal = cartTotal,
        )
        if (cartTierInteractionData == null) return null

        val message = if (cartTierInteractionData.nextDiscountUnlocked) {
            stringTranslator.get(
                "cart.volume_pricing.upsell.unlocked_tier",
                cartTierInteractionData.nextDiscountPercentage,
            )
        } else {
            val remainingDollarsToDiscount = cartTierInteractionData.amountToNextDiscount!!
            val formattedMoney = moneyFormatter.format(
                moneyChanger.convert(remainingDollarsToDiscount, cartTotal.currency!!.toCurrencyUnit()!!),
                showCents = MoneyFormatter.ShowCents.NEVER,
            )
            stringTranslator.get(
                "cart.volume_pricing.upsell.close_to_tier",
                formattedMoney,
                cartTierInteractionData.nextDiscountPercentage,
            )
        }

        return InformationMessage(
            text = message,
            ctaText = stringTranslator.get("cart.volume_pricing.upsell.cta"),
            helpLinkUri = urlFactoryBuilderProvider.get().build(true).volumePricing().toString(),
        )
    }

    private fun getAppliedPromoAndSelectionSubtotalUSD(
        retailer: CartRetailer?,
        brandPromoCollections: Collection<BrandPromoCollection>,
        cartItemsAvailableToShipTotal: FaireMoney,
        cartItemsTotal: FaireMoney,
    ): List<AppliedBrandPromoAndSelectionSubtotalUSD> {
        val unmatchedPromos = tieredBrandPromoSelector.getSortedAppliedPromosAndSelectionSubtotalUSD(
            retailerToken = retailer?.token,
            brandPromoCollections = brandPromoCollections,
            cartItemsAvailableToShipTotal = cartItemsAvailableToShipTotal,
            cartItemsTotal = cartItemsTotal,
        )

        // Now we enact the discount matching business logic.
        return unmatchedPromos.map { unmatchedPromo ->
            val matchedPromo = unmatchedPromo.appliedBrandPromo?.let { brandPromo ->
                brandPromoDiscountMatcher.matchForRetailer(
                    value = brandPromo,
                    overrideAndMatchForPromotionalEventType = null,
                    retailer = retailer?.toBrandPromoDescriptionsRetailer(),
                )
            }

            unmatchedPromo.copy(appliedBrandPromo = matchedPromo)
        }
    }

    private fun dateTimeFormat(date: DateTime): String {
        return dateFormatter.format(date, FaireDateFormat.SHORT_DATE_WITH_YEAR)
    }

    @Trace
    private fun buildBrandCartPromo(
        appliedBrandPromoAndSelectionSubtotalUSD: AppliedBrandPromoAndSelectionSubtotalUSD?,
        currency: CurrencyUnit,
    ): BrandCartPromo? {
        val appliedBrandPromo = appliedBrandPromoAndSelectionSubtotalUSD?.appliedBrandPromo
        val discountCents = appliedBrandPromo?.discountCents
        val discountBps = appliedBrandPromo?.discountBps
        val totalCents = appliedBrandPromoAndSelectionSubtotalUSD?.subTotalApplicableForDiscountInUSD?.amountCents

        return appliedBrandPromo?.let { promo ->
            BrandCartPromo(
                freeShipping = promo.freeShipping,
                minimumAmount = promo.minimumAmount?.let { moneyChanger.convert(it, currency) },
                token = promo.token,
                code = promo.code,
                discountBps = promo.discountBps,
                discountAmount = promo.discountAmount?.let { moneyChanger.convert(it, currency) },
                promotionValue = when {
                    // Use USD, since it is being used to determine the applied promo
                    discountCents != null && discountCents > 0 -> moneyOf(-discountCents, CurrencyUnit.USD)
                    totalCents != null && discountBps != null && discountBps > 0 ->
                        moneyOf(-totalCents, CurrencyUnit.USD).computeDiscountAmount(discountBps)
                    else -> null
                },
            )
        }
    }

    private fun getFreeNudgeState(
        showMarketplaceEducation: Boolean,
        hasNonReturnableItems: Boolean,
        hasOrderedFromBrand: Boolean?,
    ): BrandCartV2.FreeNudgeState {
        return when {
            showMarketplaceEducation && !hasNonReturnableItems ->
                BrandCartV2.FreeNudgeState.RETAILER_FIRST_ORDER_NUDGE
            hasOrderedFromBrand == false && !hasNonReturnableItems -> BrandCartV2.FreeNudgeState.BRAND_FIRST_ORDER_NUDGE
            else -> BrandCartV2.FreeNudgeState.NO_NUDGE
        }
    }

    private fun getPromoLabel(
        volumeBasedDiscountTier: VolumeBasedDiscountTierEnum,
    ): PromoLabel? {
        val promoLabel = if (volumeBasedDiscountTier == VolumeBasedDiscountTierEnum.NONE) {
            null
        } else {
            PromoLabel(
                text = stringTranslator.get(
                    "volume_pricing.search_suggestion.pricing",
                    volumeBasedDiscountTier.discountPct(),
                ),
                icon = FaireIcon(type = FaireIcon.Type.VOLUME_BASED_DISCOUNT),
            )
        }
        return promoLabel
    }

    private fun generateCartItemTooltips(
        brandCart: BrandCart,
        appliedBrandPromo: BrandPromo?,
    ): Map<String, String> {
        return if (appliedBrandPromo?.excludesPreordersFromDiscount == true) {
            brandCart.items.asSequence()
                .filter { it.preordered == true }
                .associate { it.token!! to stringTranslator.get("cart_items.market_promo_excluding_preorders.tooltip") }
        } else {
            mapOf()
        }
    }

    private data class EstimatedDateRanges(
        val estimatedGetByDateRange: String?,
        val estimatedShipDateRange: String?,
    )
}
