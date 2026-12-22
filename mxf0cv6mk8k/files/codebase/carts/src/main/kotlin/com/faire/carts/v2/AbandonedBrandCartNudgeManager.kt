package com.faire.carts.v2

import com.faire.api.ApiException
import com.faire.api.NotFoundException
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.carts.CoreCartSetting.ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201
import com.faire.carts.CoreCartSetting.FS_ABANDONED_CART_NUDGE_260617
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.nudges.CartsNudgeHelper
import com.faire.carts.nudges.FaireSourceCartItemImageSelector
import com.faire.carts.nudges.FaireSourceInsiderMessagingHelper
import com.faire.carts.nudges.NudgeShipmentResolver
import com.faire.carts.producers.ShowVerticalImageryProducer
import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest
import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest.NudgeType
import com.faire.carts.proto.GetAbandonedBrandCartNudgeRequest
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection.MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection.TOUCHED_3_TO_14_DAYS_PROMO_FIRST
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeLogInput
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeRequestLogger
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.EventRecorder
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.localization.StringTranslator
import com.faire.money.MoneyChanger
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse
import com.faire.proto.carts.AbandonedBrandCartNudgeResponse.BrandCartPromoState
import com.faire.proto.carts.AcknowledgeBrandCartNudgedResponse
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response.BrandCartNudge
import com.faire.proto.carts.GetAbandonedBrandCartNudgeV3Response.FaireSourceCartNudge
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.Image
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.RecordClientEventRequest
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimiter
import com.faire.ratelimit.RateLimiterFactory
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.CoreInsiderNuxService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_TITLE_COLOR
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.retailers.insider.InsiderMessageBannerFactory
import com.faire.retailers.insider.producers.FreeShippingStatusProducer
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.util.UUID

private const val PRODUCT_IMAGE_TO_SHOW_COUNT = 7
private const val NUDGE_SHOWN_EVENT_KEY = "cart-abandoned_brand_cart_nudge_shown-view"

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class AbandonedBrandCartNudgeManager @Inject constructor(
    private val cartDataFetcher: CartDataFetcher,
    private val brandPromoCollectionFetcher: BrandPromoCollectionFetcher,
    private val cartAuthChecker: CartAuthChecker,
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val sessionDataProvider: SessionDataProvider,
    private val dataLoader: DataLoader,
    private val processor: Processor,
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val brandPromoStringCalculator: BrandPromoStringCalculator,
    private val rateLimiterFactory: RateLimiterFactory,
    private val faireFundedPromoService: FaireFundedPromoService,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val freeShippingStatusProducer: FreeShippingStatusProducer,
    private val cartsNudgeHelper: CartsNudgeHelper,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val settings: Settings,
    private val coreInsiderNuxService: CoreInsiderNuxService,
    private val insiderNuxToastMessageGenerator: InsiderNuxToastMessageGenerator,
    private val stringTranslator: StringTranslator,
    private val retailerFaireSourceNudgeDismissalService: RetailerFaireSourceNudgeDismissalService,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val moneyChanger: MoneyChanger,
    private val faireSourceInsiderMessagingHelper: FaireSourceInsiderMessagingHelper,
    private val showVerticalImageryProducer: ShowVerticalImageryProducer,
    private val nudgeRequestLogger: AbandonedBrandCartNudgeRequestLogger,
    private val eventRecorder: EventRecorder,
    private val clock: Clock,
    private val trafficChecker: AbandonedBrandCartNudgeTrafficChecker,
    private val bannerFactory: InsiderMessageBannerFactory,
) {
    fun getAbandonedBrandCartNudge(request: GetAbandonedBrandCartNudgeRequest): AbandonedCartNudge? {
        val cartToken = request.cartToken!!.toToken<CART>()
        cartAuthChecker.assertCartAccess(cartToken)
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken ?: throw ApiException.forbidden()
        if (isLimitReached(retailerToken)) {
            return null
        }
        val retailer = try {
            actionScopedCartRetailer.get()
        } catch (e: NotFoundException) {
            logger.warn(e.message ?: "Retailer $retailerToken not found")
            return null
        }
        val brandCartCandidates = dataLoader.getAbandonedBrandCartCandidates(cartToken).mapNotNullToSet { it.brandCart }
        if (brandCartCandidates.isEmpty()) return null

        val filteredBrandCartCandidates = brandCartCandidates
            .filter { brandCart ->
                brandCart.lastUpdatedByRetailerAt != null &&
                    (
                        brandCart.nudgeAcknowledgedAt == null ||
                            brandCart.nudgeAcknowledgedAt!! < brandCart.lastUpdatedByRetailerAt!!
                        )
            }
        if (filteredBrandCartCandidates.isEmpty()) return null

        val candidateCartBrandTokens = filteredBrandCartCandidates.mapToSet { it.brandToken!!.toToken<BRAND>() }
        val brandPromoCollections = brandPromoCollectionFetcher.batchGetCatalogPromoCollectionsForRetailer(
            retailerToken = retailer.token,
            brandTokens = candidateCartBrandTokens,
        )
        val isFaireSourceEligibleRetailer = faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
            retailerToken = retailerToken,
        )
        val isFaireSourceAbandonedNudgeEnabled = RetailerSessionData.fromSessionData(sessionData)
            ?.let { settings.get(it, FS_ABANDONED_CART_NUDGE_260617) }
            ?: false
        val candidates = buildCandidates(
            filteredBrandCartCandidates = filteredBrandCartCandidates,
            brandPromoCollections = brandPromoCollections,
            retailerToken = retailerToken,
            includeFaireSourceCandidate = isFaireSourceAbandonedNudgeEnabled &&
                isFaireSourceEligibleRetailer,
        )

        val requestedAt = clock.currentInstant()
        val mostRecentlyTouchedCandidate = AbandonedBrandCartNudgeCandidates.mostRecentlyTouchedPromo24hHeadStart(
            candidates,
        )
        val touched3To14DaysPromoFirstCandidate = AbandonedBrandCartNudgeCandidates.touched3To14DaysPromoFirst(
            candidates = candidates,
            brandPromoCollections = brandPromoCollections,
            requestedAt = requestedAt,
        )
        val picksDiffer = mostRecentlyTouchedCandidate != touched3To14DaysPromoFirstCandidate
        val treatmentNudge = if (picksDiffer && isInPrioritizationTreatment(sessionData)) {
            hydrateCandidate(
                candidate = touched3To14DaysPromoFirstCandidate,
                retailer = retailer,
                retailerToken = retailerToken,
                cartToken = cartToken,
                sessionData = sessionData,
                isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
            )
        } else {
            null
        }
        val shownCandidate = if (treatmentNudge != null) {
            touched3To14DaysPromoFirstCandidate
        } else {
            mostRecentlyTouchedCandidate
        }
        val nudge = treatmentNudge ?: hydrateCandidate(
            candidate = mostRecentlyTouchedCandidate,
            retailer = retailer,
            retailerToken = retailerToken,
            cartToken = cartToken,
            sessionData = sessionData,
            isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
        )
        val nudgeRequestId = nudgeRequestLogger.record(
            sessionData = sessionData,
            input = AbandonedBrandCartNudgeLogInput(
                retailerToken = retailerToken,
                cartToken = cartToken,
                brandCarts = filteredBrandCartCandidates,
                brandPromoCollections = brandPromoCollections,
                picks = mapOf(
                    MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to mostRecentlyTouchedCandidate,
                    TOUCHED_3_TO_14_DAYS_PROMO_FIRST to touched3To14DaysPromoFirstCandidate,
                ),
                shownCandidate = shownCandidate,
                requestedAt = requestedAt,
                nudgeReturned = nudge != null,
            ),
        )
        return when (nudge) {
            null -> null
            is AbandonedBrandCartNudge -> nudge.copy(nudgeRequestId = nudgeRequestId)
            is AbandonedFaireSourceCartNudge -> nudge.copy(nudgeRequestId = nudgeRequestId)
        }
    }

    private fun isInPrioritizationTreatment(sessionData: SessionData): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return if (trafficChecker.isRetailerTraffic(sessionData)) {
            settings.getAndRecordAssignment(retailerSessionData, ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        } else {
            settings.get(retailerSessionData, ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
    }

    private fun hydrateCandidate(
        candidate: Candidate,
        retailer: CartRetailer,
        retailerToken: Token<RETAILER>,
        cartToken: Token<CART>,
        sessionData: SessionData,
        isFaireSourceEligibleRetailer: Boolean,
    ): AbandonedCartNudge? {
        return when (candidate) {
            is BrandCandidate -> hydrateBrandCandidate(
                retailer = retailer,
                retailerToken = retailerToken,
                cartToken = cartToken,
                sessionData = sessionData,
                selectedBrandCart = candidate.brandCart,
                isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
            )
            is FaireSourceCandidate -> hydrateFaireSourceCandidate(
                retailer = retailer,
                sessionData = sessionData,
                cartToken = cartToken,
                constituentCarts = candidate.constituentCarts,
            )
        }
    }

    private fun buildCandidates(
        filteredBrandCartCandidates: Collection<BrandCart>,
        brandPromoCollections: Map<Token<BRAND>, List<BrandPromoCollection>>,
        retailerToken: Token<RETAILER>,
        includeFaireSourceCandidate: Boolean,
    ): List<Candidate> {
        val brandCandidates = filteredBrandCartCandidates.map { brandCart ->
            AbandonedBrandCartNudgeCandidates.brandCandidate(brandCart, brandPromoCollections)
        }
        val faireSourceCandidate = if (includeFaireSourceCandidate) {
            maybeBuildFaireSourceCandidate(
                filteredBrandCartCandidates = filteredBrandCartCandidates,
                retailerToken = retailerToken,
            )
        } else {
            null
        }
        return brandCandidates + listOfNotNull(faireSourceCandidate)
    }

    private fun maybeBuildFaireSourceCandidate(
        filteredBrandCartCandidates: Collection<BrandCart>,
        retailerToken: Token<RETAILER>,
    ): FaireSourceCandidate? {
        val fbfBrandCarts = filteredBrandCartCandidates.filter { brandCart ->
            brandCart.fulfilledByFaireBenefitsType == FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
        }
        if (fbfBrandCarts.size < 2) return null

        val faireSourceLastUpdatedByRetailerAt = fbfBrandCarts.maxOf { it.lastUpdatedByRetailerAt!! }
        val dismissedAt = dataLoader.getFaireSourceNudgeDismissedAt(retailerToken)
        if (AbandonedBrandCartNudgeCandidates.isDismissalAtOrAfterCartTouch(dismissedAt, faireSourceLastUpdatedByRetailerAt)) {
            return null
        }

        return AbandonedBrandCartNudgeCandidates.faireSourceCandidate(fbfBrandCarts)
    }

    private fun hydrateFaireSourceCandidate(
        retailer: CartRetailer,
        sessionData: SessionData,
        cartToken: Token<CART>,
        constituentCarts: List<BrandCart>,
    ): AbandonedFaireSourceCartNudge? {
        val brandTokens = constituentCarts.mapToSet { it.brandToken!!.toToken<BRAND>() }
        val validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
            cartToken = cartToken,
            brandTokens = brandTokens,
            retailerToken = retailer.token,
        )
        val cartData = cartDataFetcher.getCartData(
            retailer = retailer,
            validatedGetCartRequest = validatedGetCartRequest,
        )
        val faireSourceCartNudgeInfo = cartsNudgeHelper.getFaireSourceCartNudgeInfo(
            retailer = retailer,
            brandTokens = brandTokens,
            cartData = cartData,
        ) ?: return null

        val minimum = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount()
        val cartItemsByBrandToken = cartData.cartItems.groupBy { it.brandToken!!.toToken<BRAND>() }
        val imagesLists = constituentCarts.mapNotNull { brandCart ->
            cartItemsByBrandToken[brandCart.brandToken!!.toToken<BRAND>()]
                ?.mapNotNull { cartItem -> FaireSourceCartItemImageSelector.cartItemImage(cartData, cartItem) }
        }
        val cartItemImages = FaireSourceCartItemImageSelector.takeRoundRobin(
            imagesLists = imagesLists,
            maxImages = PRODUCT_IMAGE_TO_SHOW_COUNT,
        )
        val amountBelowMinimum = minimum - moneyChanger.convert(faireSourceCartNudgeInfo.total, CurrencyUnit.USD)
        val brands = brandTokens.associateWith { cartData.brands.getValue(it) }
        val insiderMessaging = faireSourceInsiderMessagingHelper.resolveInsiderMessaging(
            cartRetailer = retailer,
            sessionData = sessionData,
            brands = brands,
            brandStats = faireSourceCartNudgeInfo.brandStatsByBrandToken,
            currencyUnit = faireSourceCartNudgeInfo.currencyUnit,
            validatedGetCartRequest = validatedGetCartRequest,
        )
        val insiderLabelV2 = insiderMessaging.insiderLabel

        return AbandonedFaireSourceCartNudge(
            name = stringTranslator.get("cart.faire_source_nudge.name"),
            total = faireSourceCartNudgeInfo.total,
            minimum = minimum,
            amountBelowMinimum = amountBelowMinimum,
            cartItemImages = cartItemImages,
            cartSize = faireSourceCartNudgeInfo.cartSize,
            insiderLabelV2 = insiderLabelV2,
            title = if ((amountBelowMinimum.amountCents ?: 0) <= 0) {
                stringTranslator.get("cart.abandoned_brand_cart_nudge.faire_source_cart_title.above_minimum")
            } else {
                stringTranslator.get("cart.abandoned_brand_cart_nudge.title.below_minimum")
            },
            nudgeRequestId = null,
        )
    }

    private fun hydrateBrandCandidate(
        retailer: CartRetailer,
        retailerToken: Token<RETAILER>,
        cartToken: Token<CART>,
        sessionData: SessionData,
        selectedBrandCart: BrandCart,
        isFaireSourceEligibleRetailer: Boolean,
    ): AbandonedBrandCartNudge? {
        val brandTokenString = selectedBrandCart.brandToken!!
        val brandToken = brandTokenString.toToken<BRAND>()
        val cartData = cartDataFetcher.getCartData(
            retailer = retailer,
            validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
                cartToken = cartToken,
                brandTokens = setOf(brandToken),
                retailerToken = retailerToken,
            ),
        )
        val cartNudgeInfo = cartsNudgeHelper.getCartNudgeInfo(
            retailer = retailer,
            brandToken = brandToken,
            cartData = cartData,
            sessionData = sessionData,
        ) ?: return null
        val brandStats = cartNudgeInfo.brandStats

        val brand = cartData.brands.getValue(brandToken)
        val brandCart = cartData.brandCarts.single { it.brandToken?.toToken<BRAND>() == brandToken }
        val nudgeShipment = cartNudgeInfo.shipment
        val nudgeProductTokens = nudgeShipment.cartItems.mapNotNullToSet { it.productToken?.toToken<PRODUCT>() }
        val brandCartItemImages = cartData.products
            .filterKeys { it in nudgeProductTokens }
            .values
            .mapNotNull { it.bestImage }
            .take(PRODUCT_IMAGE_TO_SHOW_COUNT)

        val insiderBenefitsByBrands = insiderBenefitService.getBenefitsByBrands(
            retailer.toInsiderFreeShippingCheckerRetailer(),
            listOf(
                InsiderBenefitsFetcherBrand(
                    token = brandToken,
                    basedIn = brand.basedIn,
                    shipsFromCountry = brand.shipsFrom,
                ),
            ),
        )
        val showInsiderLabel = insiderBenefitsByBrands[brandToken]?.benefits?.isNotEmpty() == true &&
            retailer.hasActiveInsiderMembership()
        val insiderLabel = if (showInsiderLabel) {
            InformationMessage(text = stringTranslator.get("cart.insider_label.free_shipping"))
        } else {
            null
        }

        val freeShippingStatuses = freeShippingStatusProducer.produces(
            cartBrands = cartData.brands,
            cartRetailer = retailer,
        )
        val hasAnyFreeShipping = freeShippingStatuses[brandToken]?.isNotEmpty() == true
        val hasInsiderFreeShipping = freeShippingStatuses[brandToken]?.any { freeShippingStatus ->
            freeShippingStatus.reason == FreeShippingReason.SELECT_FREE_SHIPPING
        } == true

        val faireFundedPromo = faireFundedPromoService.getFaireFundedPromosForCurrentSession(setOf(brandToken))[brandToken]
        val abandonedCartPromoDisplayTexts = brandPromoStringCalculator.getAbandonedCartPromoDisplayTexts(
            brandToken = brandToken,
            retailer = BrandPromoStringCalculator.BrandPromoStringCalculatorRetailer(
                token = retailerToken,
                country = retailer.country.iso3166alpha3.name,
            ),
            faireFundedPromos = listOfNotNull(faireFundedPromo),
            abandonedBrandCart = brandCart,
            hasInsiderFreeShipping = hasInsiderFreeShipping,
            hasFreeShippingForBrand = hasAnyFreeShipping,
            brandStats = brandStats,
        )
        val promotionDescription = abandonedCartPromoDisplayTexts.firstOrNull()?.promoTitle

        val isFaireSource = brandCart.fulfilledByFaireBenefitsType == FULFILLED_BY_FAIRE_LAUNCH_BENEFITS &&
            isFaireSourceEligibleRetailer
        val faireSourceLabel = if (isFaireSource) {
            FaireSourceLabelProvider.generateFaireSourceLabel()
        } else {
            null
        }

        val shouldShowVerticalImagery = showVerticalImageryProducer.produces(setOf(brandToken))[brandToken] == true

        val nuxNudgeFields = buildNuxNudgeFields(
            sessionData = sessionData,
            retailer = retailer,
            brandToken = brandToken,
            insiderBenefitsByBrand = insiderBenefitsByBrands,
            nudgeShipment = nudgeShipment,
        )

        return AbandonedBrandCartNudge(
            brandToken = brandTokenString,
            brandName = brand.name,
            brandCartTotal = nudgeShipment.total,
            brandMinimum = brandStats.minimumAmount,
            amountBelowMinimum = nudgeShipment.amountBelowMinimum,
            brandCartSize = cartNudgeInfo.brandCartSize,
            promotionDescription = promotionDescription,
            brandCartItemImages = brandCartItemImages,
            brandAvatarImage = brand.profileImage,
            showInsiderLabel = showInsiderLabel,
            insiderLabel = insiderLabel,
            showTopShopBadge = brand.isCurrentlyTopShop,
            numberOfPromos = abandonedCartPromoDisplayTexts.size,
            isFaireSource = isFaireSource,
            faireSourceLabel = faireSourceLabel,
            title = nuxNudgeFields.title,
            nudgeTitle = if ((nudgeShipment.amountBelowMinimum.amountCents ?: 0) <= 0) {
                stringTranslator.get("cart.abandoned_brand_cart_nudge.brand_cart_title.above_minimum")
            } else {
                stringTranslator.get("cart.abandoned_brand_cart_nudge.title.below_minimum")
            },
            insiderInformationMessages = nuxNudgeFields.messages,
            shouldShowVerticalImagery = shouldShowVerticalImagery,
            featuredShipmentLabel = nudgeShipment.label,
            nudgeRequestId = null,
        )
    }

    private data class NuxNudgeFields(
        val title: String?,
        val messages: List<InformationMessage>,
    )

    private fun buildNuxNudgeFields(
        sessionData: SessionData,
        retailer: CartRetailer,
        brandToken: Token<BRAND>,
        insiderBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        nudgeShipment: NudgeShipmentResolver.NudgeShipment,
    ): NuxNudgeFields {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)
            ?: return NuxNudgeFields(title = null, messages = listOf())
        // Non-assigning read: see [INSIDER_NUX_XP_260508]. Do not switch to getAndRecordAssignment here.
        if (!settings.get(retailerSessionData, INSIDER_NUX_XP_260508)) {
            return NuxNudgeFields(title = null, messages = listOf())
        }

        val experienceState = if (coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(retailer.insiderMemberships)) {
            coreInsiderNuxService.getInsiderExperienceState(retailer.token, retailer.insiderMemberships)
        } else {
            InsiderExperienceState.UNENROLLED
        }
        val currencyUnit = retailer.currencyUnit ?: CurrencyUnit.USD
        val aboveBrandMinimum = nudgeShipment.amountBelowMinimum <= moneyOf(0L, currencyUnit)
        val nuxMessage = insiderNuxToastMessageGenerator.buildNuxToastMessages(
            experienceState = experienceState,
            applicableInsiderBenefits = insiderBenefitsByBrand,
            brandToItemTotal = mapOf(brandToken to nudgeShipment.checkoutTotal),
            brandsOverBrandMinimum = mapOf(brandToken to aboveBrandMinimum),
            currencyUnit = currencyUnit,
        )[brandToken]
        val clientNuxMessage = nuxMessage?.let { toModalInformationMessage(it) }

        val title = if (experienceState == InsiderExperienceState.TRIAL && nuxMessage != null) {
            stringTranslator.get("cart.abandoned_brand_cart_nudge.title.trial_free_shipping")
        } else {
            stringTranslator.get("cart.abandoned_brand_cart_nudge.title.keep_shopping_brand")
        }
        return NuxNudgeFields(title = title, messages = listOfNotNull(clientNuxMessage))
    }

    private fun toModalInformationMessage(message: InformationMessage): InformationMessage {
        val titleColor = if (actionScopedRequestInformation.getIfInScope()?.isMobileApp == true) {
            settings.get(INSIDER_TITLE_COLOR)
        } else {
            message.titleColor
        }
        return message.copy(
            titleColor = titleColor,
            banner = bannerFactory.buildInsider(
                backgroundColor = message.backgroundColor,
                label = message.title,
                labelColor = titleColor,
                htmlText = message.text,
            ),
        )
    }

    fun acknowledgeBrandCartNudged(
        cartToken: Token<CART>,
        request: AcknowledgeBrandCartNudgedRequest,
    ): AcknowledgeBrandCartNudgedResponse {
        cartAuthChecker.assertCartAccess(cartToken)
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken ?: throw ApiException.forbidden()
        if (request.nudgeType == NudgeType.FAIRE_SOURCE) {
            retailerFaireSourceNudgeDismissalService.recordDismissal(retailerToken)
            recordNudged(retailerToken)
            recordNudgeShown(sessionData, request)
            return AcknowledgeBrandCartNudgedResponse(
                brandToken = request.brandToken,
            )
        }

        val brandTokenString = request.brandToken ?: throw ApiException.badRequest("Missing brand token")
        val brandToken = brandTokenString.toToken<BRAND>()
        if (processor.acknowledgeBrandCartNudged(cartToken, brandToken)) {
            recordNudged(retailerToken)
            recordNudgeShown(sessionData, request)
            return AcknowledgeBrandCartNudgedResponse(
                brandToken = brandTokenString,
            )
        }
        throw ApiException.notFound(message = "Could not find matching brand cart")
    }

    private fun recordNudgeShown(sessionData: SessionData, request: AcknowledgeBrandCartNudgedRequest) {
        val nudgeRequestId = request.nudgeRequestId?.takeIf { isNudgeRequestId(it) } ?: return
        eventRecorder.recordPeteEvent(
            sessionData = sessionData,
            request = RecordClientEventRequest(
                eventKey = NUDGE_SHOWN_EVENT_KEY,
                parameterTokens = listOf(
                    nudgeRequestId,
                    request.nudgeType?.name.orEmpty(),
                    request.brandToken.orEmpty(),
                ),
            ),
            clientInitiated = false,
        )
    }

    private fun isNudgeRequestId(value: String): Boolean {
        return runCatching { UUID.fromString(value) }.getOrNull()?.toString() == value
    }

    private fun getOneNudgeRateLimiter(): RateLimiter {
        return rateLimiterFactory.get(RateLimitConfiguration.SHOW_ABANDONED_BRAND_CART_PER_NUDGE)
    }

    private fun recordNudged(retailerToken: Token<RETAILER>) {
        getOneNudgeRateLimiter().tryAcquire(retailerToken)
    }

    private fun isLimitReached(retailerToken: Token<RETAILER>): Boolean =
        !getOneNudgeRateLimiter().checkAllowed(retailerToken.id)

    interface DataLoader {
        fun getAbandonedBrandCartCandidates(cartToken: Token<CART>): List<BrandCartWithoutItemsField>

        fun getFaireSourceNudgeDismissedAt(retailerToken: Token<RETAILER>): DateTime?
    }

    interface Processor {
        fun acknowledgeBrandCartNudged(cartToken: Token<CART>, brandToken: Token<BRAND>): Boolean
    }
}

internal sealed interface AbandonedCartNudge

internal data class AbandonedBrandCartNudge(
    val brandToken: String,
    val brandName: String,
    val brandCartTotal: FaireMoney,
    val brandMinimum: FaireMoney,
    val amountBelowMinimum: FaireMoney,
    val brandCartSize: Int,
    val promotionDescription: String?,
    val brandCartItemImages: List<Image>,
    val brandAvatarImage: Image?,
    val showInsiderLabel: Boolean,
    val insiderLabel: InformationMessage?,
    val showTopShopBadge: Boolean,
    val numberOfPromos: Int,
    val isFaireSource: Boolean,
    val faireSourceLabel: InformationMessage?,
    val title: String?,
    val nudgeTitle: String,
    val insiderInformationMessages: List<InformationMessage>,
    val shouldShowVerticalImagery: Boolean,
    val featuredShipmentLabel: String?,
    val nudgeRequestId: String?,
) : AbandonedCartNudge

internal data class AbandonedFaireSourceCartNudge(
    val name: String,
    val total: FaireMoney,
    val minimum: FaireMoney,
    val amountBelowMinimum: FaireMoney,
    val cartItemImages: List<Image>,
    val cartSize: Int,
    val insiderLabelV2: InsiderLabel?,
    val title: String,
    val nudgeRequestId: String?,
) : AbandonedCartNudge

internal fun AbandonedCartNudge?.toAbandonedCartNudgeV2Response(): AbandonedBrandCartNudgeResponse {
    if (this !is AbandonedBrandCartNudge) return AbandonedBrandCartNudgeResponse()
    return AbandonedBrandCartNudgeResponse(
        brandToken = brandToken,
        brandName = brandName,
        brandCartTotal = brandCartTotal,
        brandMinimum = brandMinimum,
        amountBelowMinimum = amountBelowMinimum,
        brandCartSize = brandCartSize,
        promotionDescription = promotionDescription,
        brandCartItemImages = brandCartItemImages,
        brandAvatarImage = brandAvatarImage,
        showInsiderLabel = showInsiderLabel,
        showTopShopBadge = showTopShopBadge,
        promoState = when (numberOfPromos) {
            0 -> BrandCartPromoState.NO_PROMO
            1 -> BrandCartPromoState.SINGLE_PROMO
            else -> BrandCartPromoState.MULTIPLE_PROMOS
        },
        isFaireSource = isFaireSource,
        title = title,
        insiderInformationMessages = insiderInformationMessages,
        featuredShipmentLabel = featuredShipmentLabel,
    )
}

internal fun AbandonedCartNudge?.toAbandonedBrandCartNudgeV3Response(): GetAbandonedBrandCartNudgeV3Response {
    return when (this) {
        null -> GetAbandonedBrandCartNudgeV3Response()
        is AbandonedBrandCartNudge -> GetAbandonedBrandCartNudgeV3Response(
            title = title,
            insiderInformationMessages = insiderInformationMessages,
            brandCartNudge = BrandCartNudge(
                brandToken = brandToken,
                name = brandName,
                total = brandCartTotal,
                minimum = brandMinimum,
                amountBelowMinimum = amountBelowMinimum,
                cartItemImages = brandCartItemImages,
                cartSize = brandCartSize,
                promotionDescription = promotionDescription,
                brandAvatarImage = brandAvatarImage,
                showTopShopBadge = showTopShopBadge,
                promoState = when (numberOfPromos) {
                    0 -> BrandCartNudge.BrandCartPromoState.NO_PROMO
                    1 -> BrandCartNudge.BrandCartPromoState.SINGLE_PROMO
                    else -> BrandCartNudge.BrandCartPromoState.MULTIPLE_PROMOS
                },
                insiderLabel = insiderLabel,
                isFaireSource = isFaireSource,
                faireSourceLabel = faireSourceLabel,
                title = nudgeTitle,
                shouldShowVerticalImagery = shouldShowVerticalImagery,
                featuredShipmentLabel = featuredShipmentLabel,
            ),
            nudgeRequestId = nudgeRequestId,
        )
        is AbandonedFaireSourceCartNudge -> GetAbandonedBrandCartNudgeV3Response(
            faireSourceCartNudge = FaireSourceCartNudge(
                name = name,
                total = total,
                minimum = minimum,
                amountBelowMinimum = amountBelowMinimum,
                cartItemImages = cartItemImages,
                cartSize = cartSize,
                insiderLabelV2 = insiderLabelV2,
                title = title,
            ),
            nudgeRequestId = nudgeRequestId,
        )
    }
}
