package com.faire.carts.v2

import com.faire.api.NotFoundException
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoStringCalculator
import com.faire.brand.promos.BrandPromoStringCalculator.AbandonedCartPromoDisplayText
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.CartProductForCartRetrievalFixture
import com.faire.carts.CartRetailerFixture
import com.faire.carts.CoreCartSetting.ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201
import com.faire.carts.CoreCartSetting.FS_ABANDONED_CART_NUDGE_260617
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.nudges.CartsNudgeHelper
import com.faire.carts.nudges.FaireSourceInsiderMessagingHelper
import com.faire.carts.nudges.NudgeShipmentResolver
import com.faire.carts.producers.ShowVerticalImageryProducer
import com.faire.carts.proto.GetAbandonedBrandCartNudgeRequest
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection.MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START
import com.faire.carts.v2.AbandonedBrandCartNudgeSelection.TOUCHED_3_TO_14_DAYS_PROMO_FIRST
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeLogInput
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeRequestLogger
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.server_driven_ui_converters.SDUIRichTextElementBuilder
import com.faire.money.MoneyChanger
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.Image
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimiter
import com.faire.ratelimit.RateLimiterFactory
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderNuxService
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_NUX_XP_260508
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_TITLE_COLOR
import com.faire.retailers.insider.InsiderExperienceState
import com.faire.retailers.insider.InsiderMessageBannerFactory
import com.faire.retailers.insider.LeanMembership
import com.faire.retailers.insider.producers.FreeShippingStatusProducer
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration
import java.time.Instant

private const val NUDGE_REQUEST_ID = "0b6f5f8e-3c1a-4d5e-9f2b-7a8c9d0e1f23"
private val REQUESTED_AT = Instant.ofEpochMilli(1_790_000_000_000L)

@TagProductArea(ProductArea.CART)
internal class AbandonedBrandCartNudgeManagerUnitTest {
    private val cartToken = Token.generate<CART>()
    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    private val cartDataFetcher = mockk<CartDataFetcher>()
    private val brandPromoCollectionFetcher = mockk<BrandPromoCollectionFetcher>()
    private val cartAuthChecker = mockk<CartAuthChecker>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val dataLoader = mockk<AbandonedBrandCartNudgeManager.DataLoader>()
    private val processor = mockk<AbandonedBrandCartNudgeManager.Processor>()
    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val brandPromoStringCalculator = mockk<BrandPromoStringCalculator>()
    private val rateLimiterFactory = mockk<RateLimiterFactory>()
    private val rateLimiter = mockk<RateLimiter>()
    private val faireFundedPromoService = mockk<FaireFundedPromoService>()
    private val getCartRequestValidator = mockk<ValidatedGetCartRequest.Validator>()
    private val freeShippingStatusProducer = mockk<FreeShippingStatusProducer>()
    private val cartsNudgeHelper = mockk<CartsNudgeHelper>()
    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val settings = mockk<Settings>()
    private val coreInsiderNuxService = mockk<CoreInsiderNuxService>()
    private val insiderNuxToastMessageGenerator = mockk<InsiderNuxToastMessageGenerator>()
    private val stringTranslator = FakeEnglishStringTranslator()
    private val retailerFaireSourceNudgeDismissalService = mockk<RetailerFaireSourceNudgeDismissalService>(relaxed = true)
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>(relaxed = true)
    private val moneyChanger = mockk<MoneyChanger>(relaxed = true)
    private val faireSourceInsiderMessagingHelper = mockk<FaireSourceInsiderMessagingHelper>(relaxed = true)
    private val showVerticalImageryProducer = mockk<ShowVerticalImageryProducer>()
    private val nudgeRequestLogger = mockk<AbandonedBrandCartNudgeRequestLogger>()
    private val loggedInputs = mutableListOf<AbandonedBrandCartNudgeLogInput>()
    private val clock = TestClock(DateTime(REQUESTED_AT.toEpochMilli()))
    private val trafficChecker = mockk<AbandonedBrandCartNudgeTrafficChecker>()

    private val oneDayAgoBrandCart = brandCart(lastUpdatedByRetailerAt = REQUESTED_AT.minus(Duration.ofDays(1)).toEpochMilli())
    private val fiveDaysAgoBrandCart = brandCart(
        brandToken = Token.generate(),
        lastUpdatedByRetailerAt = REQUESTED_AT.minus(Duration.ofDays(5)).toEpochMilli(),
    )

    private lateinit var retailer: CartRetailer
    private lateinit var sessionData: SessionData
    private lateinit var manager: AbandonedBrandCartNudgeManager
    private var retailerProvider: () -> CartRetailer = { retailer }
    private val actionScopedCartRetailer = object : ActionScoped<CartRetailer> {
        override fun get(): CartRetailer = retailerProvider()
    }

    @BeforeEach
    fun setUp() {
        retailer = CartRetailerFixture.create(token = retailerToken, cartToken = cartToken)
        sessionData = FakeRetailerSessionData(retailerToken = retailerToken)

        every { cartAuthChecker.assertCartAccess(cartToken) } returns Unit
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { nudgeRequestLogger.record(sessionData, capture(loggedInputs)) } returns NUDGE_REQUEST_ID
        every { rateLimiterFactory.get(RateLimitConfiguration.SHOW_ABANDONED_BRAND_CART_PER_NUDGE) } returns rateLimiter
        every { rateLimiter.checkAllowed(retailerToken.id) } returns true
        every { rateLimiter.tryAcquire(retailerToken) } returns true
        every { settings.get(any<RetailerSessionData>(), FS_ABANDONED_CART_NUDGE_260617) } returns false
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns false
        every { brandPromoCollectionFetcher.batchGetCatalogPromoCollectionsForRetailer(any(), any()) } returns mapOf()
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Token<RETAILER>>()) } returns false
        every { faireFundedPromoService.getFaireFundedPromosForCurrentSession(any()) } returns mapOf()
        every { actionScopedRequestInformation.getIfInScope() } returns null
        every { trafficChecker.isRetailerTraffic(sessionData) } returns true
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        } returns false
        every { settings.get(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201) } returns false

        manager = AbandonedBrandCartNudgeManager(
            cartDataFetcher = cartDataFetcher,
            brandPromoCollectionFetcher = brandPromoCollectionFetcher,
            cartAuthChecker = cartAuthChecker,
            actionScopedCartRetailer = actionScopedCartRetailer,
            sessionDataProvider = sessionDataProvider,
            dataLoader = dataLoader,
            processor = processor,
            insiderBenefitService = insiderBenefitService,
            brandPromoStringCalculator = brandPromoStringCalculator,
            rateLimiterFactory = rateLimiterFactory,
            faireFundedPromoService = faireFundedPromoService,
            getCartRequestValidator = getCartRequestValidator,
            freeShippingStatusProducer = freeShippingStatusProducer,
            cartsNudgeHelper = cartsNudgeHelper,
            faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
            settings = settings,
            coreInsiderNuxService = coreInsiderNuxService,
            insiderNuxToastMessageGenerator = insiderNuxToastMessageGenerator,
            stringTranslator = stringTranslator,
            retailerFaireSourceNudgeDismissalService = retailerFaireSourceNudgeDismissalService,
            actionScopedRequestInformation = actionScopedRequestInformation,
            faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
            moneyChanger = moneyChanger,
            faireSourceInsiderMessagingHelper = faireSourceInsiderMessagingHelper,
            showVerticalImageryProducer = showVerticalImageryProducer,
            nudgeRequestLogger = nudgeRequestLogger,
            eventRecorder = mockk(),
            clock = clock,
            trafficChecker = trafficChecker,
            bannerFactory = InsiderMessageBannerFactory.forTesting(
                SDUIRichTextElementBuilder.Factory.forTesting(
                    stringTranslator = stringTranslator,
                    slateDesignTokenConverter = mockk(relaxed = true),
                ),
            ),
        )
    }

    @Test
    fun `returns null when rate limit is reached`() {
        every { rateLimiter.checkAllowed(retailerToken.id) } returns false

        val result = manager.getAbandonedBrandCartNudge(request())

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when retailer is not found`() {
        retailerProvider = {
            throw mockk<NotFoundException>(relaxed = true) {
                every { message } returns "missing retailer"
            }
        }

        val result = manager.getAbandonedBrandCartNudge(request())

        assertThat(result).isNull()
    }

    @Test
    fun `returns null when data loader has no candidates`() {
        every { dataLoader.getAbandonedBrandCartCandidates(cartToken) } returns listOf()

        val result = manager.getAbandonedBrandCartNudge(request())

        assertThat(result).isNull()
        assertThat(loggedInputs).isEmpty()
    }

    @Test
    fun `records the request with every candidate after a brand cart is picked`() {
        val olderBrandCart = brandCart(brandToken = Token.generate(), lastUpdatedByRetailerAt = 100L)
        val newerBrandCart = brandCart(lastUpdatedByRetailerAt = 200L)
        val brandPromoCollections = mapOf(brandToken to listOf(BrandPromoCollection()))
        every {
            brandPromoCollectionFetcher.batchGetCatalogPromoCollectionsForRetailer(retailerToken, any())
        } returns brandPromoCollections
        stubHydratedBrandCart(
            brandCart = newerBrandCart,
            abandonedBrandCartCandidates = listOf(
                BrandCartWithoutItemsField(brandCart = olderBrandCart),
                BrandCartWithoutItemsField(brandCart = newerBrandCart),
            ),
        )

        manager.getAbandonedBrandCartNudge(request())

        val pick = BrandCandidate(
            brandCart = newerBrandCart,
            priority = 200L + AbandonedBrandCartNudgeCandidates.PROMOTION_BRAND_MILLISECOND_ADDITION,
        )

        assertThat(loggedInputs).containsExactly(
            AbandonedBrandCartNudgeLogInput(
                retailerToken = retailerToken,
                cartToken = cartToken,
                brandCarts = listOf(olderBrandCart, newerBrandCart),
                brandPromoCollections = brandPromoCollections,
                picks = mapOf(
                    MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to pick,
                    TOUCHED_3_TO_14_DAYS_PROMO_FIRST to pick,
                ),
                shownCandidate = pick,
                nudgeReturned = true,
                requestedAt = REQUESTED_AT,
            ),
        )
    }

    @Test
    fun `records both picks with the request time and returns the most recently touched cart`() {
        val oneDayAgoBrandCart = brandCart(lastUpdatedByRetailerAt = REQUESTED_AT.minus(Duration.ofDays(1)).toEpochMilli())
        val fiveDaysAgoBrandCart = brandCart(
            brandToken = Token.generate(),
            lastUpdatedByRetailerAt = REQUESTED_AT.minus(Duration.ofDays(5)).toEpochMilli(),
        )
        stubHydratedBrandCart(
            brandCart = oneDayAgoBrandCart,
            abandonedBrandCartCandidates = listOf(
                BrandCartWithoutItemsField(brandCart = oneDayAgoBrandCart),
                BrandCartWithoutItemsField(brandCart = fiveDaysAgoBrandCart),
            ),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        val oneDayAgoPick = BrandCandidate(
            brandCart = oneDayAgoBrandCart,
            priority = oneDayAgoBrandCart.lastUpdatedByRetailerAt!!,
        )
        assertThat(result.brandToken).isEqualTo(oneDayAgoBrandCart.brandToken)
        assertThat(loggedInputs).containsExactly(
            AbandonedBrandCartNudgeLogInput(
                retailerToken = retailerToken,
                cartToken = cartToken,
                brandCarts = listOf(oneDayAgoBrandCart, fiveDaysAgoBrandCart),
                brandPromoCollections = mapOf(),
                picks = mapOf(
                    MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to oneDayAgoPick,
                    TOUCHED_3_TO_14_DAYS_PROMO_FIRST to BrandCandidate(
                        brandCart = fiveDaysAgoBrandCart,
                        priority = fiveDaysAgoBrandCart.lastUpdatedByRetailerAt!!,
                    ),
                ),
                shownCandidate = oneDayAgoPick,
                nudgeReturned = true,
                requestedAt = REQUESTED_AT,
            ),
        )
    }

    @Test
    fun `does not read the prioritization setting when both selections pick the same cart`() {
        val brandCart = brandCart()
        stubHydratedBrandCart(brandCart)
        stubPrioritizationArm(isTreatment = true)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(brandCart.brandToken)
        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
        verify(exactly = 0) {
            settings.get(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
    }

    @Test
    fun `returns the nudge when the picked brand cart has no token`() {
        val brandCart = brandCart().copy(token = null)
        stubHydratedBrandCart(brandCart)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(brandCart.brandToken)
    }

    @Test
    fun `shows the most recently touched cart and records the assignment in control when the picks differ`() {
        stubOneDayAndFiveDaysAgoBrandCarts()

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(oneDayAgoBrandCart.brandToken)
        assertThat(loggedInputs.single().shownCandidate).isEqualTo(oneDayAgoCandidate())
        verify(exactly = 1) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
    }

    @Test
    fun `shows the 3 to 14 days cart and records the assignment in treatment when the picks differ`() {
        stubOneDayAndFiveDaysAgoBrandCarts()
        stubPrioritizationArm(isTreatment = true)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(fiveDaysAgoBrandCart.brandToken)
        assertThat(loggedInputs.single().shownCandidate).isEqualTo(fiveDaysAgoCandidate())
        assertThat(loggedInputs.single().nudgeReturned).isTrue()
        verify(exactly = 1) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
    }

    @Test
    fun `shows the most recently touched cart in treatment when the 3 to 14 days cart cannot be built`() {
        stubOneDayAndFiveDaysAgoBrandCarts()
        stubPrioritizationArm(isTreatment = true)
        every {
            cartsNudgeHelper.getCartNudgeInfo(retailer, fiveDaysAgoBrandCart.brandToken!!.toToken(), any(), sessionData)
        } returns null

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(oneDayAgoBrandCart.brandToken)
        assertThat(loggedInputs.single().shownCandidate).isEqualTo(oneDayAgoCandidate())
    }

    @Test
    fun `reads the arm without recording the assignment when it is not retailer traffic`() {
        stubOneDayAndFiveDaysAgoBrandCarts()
        every { trafficChecker.isRetailerTraffic(sessionData) } returns false
        every { settings.get(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201) } returns true

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(fiveDaysAgoBrandCart.brandToken)
        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
    }

    @Test
    fun `records the assignment when the picks differ and the request is not logged`() {
        stubOneDayAndFiveDaysAgoBrandCarts()
        every { nudgeRequestLogger.record(sessionData, any()) } returns null

        manager.getAbandonedBrandCartNudge(request())

        verify(exactly = 1) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
    }

    @Test
    fun `records the assignment when a faire source pick includes the other selection's brand cart`() {
        val fiveDaysAgoFaireSourceBrandCart = brandCart(
            brandToken = Token.generate(),
            lastUpdatedByRetailerAt = REQUESTED_AT.minus(Duration.ofDays(5)).toEpochMilli(),
            fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )
        val oneDayAgoFaireSourceBrandCart = brandCart(
            lastUpdatedByRetailerAt = REQUESTED_AT.minus(Duration.ofDays(1)).toEpochMilli(),
            fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )
        val validatedRequest = mockk<ValidatedGetCartRequest>()
        every { settings.get(any<RetailerSessionData>(), FS_ABANDONED_CART_NUDGE_260617) } returns true
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken) } returns true
        every { dataLoader.getFaireSourceNudgeDismissedAt(retailerToken) } returns null
        every { dataLoader.getAbandonedBrandCartCandidates(cartToken) } returns listOf(
            BrandCartWithoutItemsField(brandCart = fiveDaysAgoFaireSourceBrandCart),
            BrandCartWithoutItemsField(brandCart = oneDayAgoFaireSourceBrandCart),
        )
        every { getCartRequestValidator.validateBrandCartsRequest(cartToken, any(), retailerToken) } returns validatedRequest
        every { cartDataFetcher.getCartData(retailer, validatedRequest) } returns CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = listOf(),
            brandCarts = listOf(fiveDaysAgoFaireSourceBrandCart, oneDayAgoFaireSourceBrandCart),
            brands = mapOf(),
            products = mapOf(),
            productOptions = mapOf(),
        )
        every { cartsNudgeHelper.getFaireSourceCartNudgeInfo(retailer, any(), any()) } returns null

        manager.getAbandonedBrandCartNudge(request())

        assertThat(loggedInputs.single().picks).isEqualTo(
            mapOf(
                MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to FaireSourceCandidate(
                    constituentCarts = listOf(fiveDaysAgoFaireSourceBrandCart, oneDayAgoFaireSourceBrandCart),
                    priority = oneDayAgoFaireSourceBrandCart.lastUpdatedByRetailerAt!!,
                ),
                TOUCHED_3_TO_14_DAYS_PROMO_FIRST to BrandCandidate(
                    brandCart = fiveDaysAgoFaireSourceBrandCart,
                    priority = fiveDaysAgoFaireSourceBrandCart.lastUpdatedByRetailerAt!!,
                ),
            ),
        )
        verify(exactly = 1) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        }
    }

    @Test
    fun `returns the nudge with the id of the recorded request`() {
        stubHydratedBrandCart(brandCart())

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.nudgeRequestId).isEqualTo(NUDGE_REQUEST_ID)
    }

    @Test
    fun `records that the nudge was not returned when it cannot be built after the pick`() {
        val brandCart = brandCart()
        stubHydratedBrandCart(brandCart)
        every { cartsNudgeHelper.getCartNudgeInfo(any(), any(), any(), any()) } returns null

        val result = manager.getAbandonedBrandCartNudge(request())

        assertThat(result).isNull()
        val pick = BrandCandidate(brandCart = brandCart, priority = 200L)

        assertThat(loggedInputs).containsExactly(
            AbandonedBrandCartNudgeLogInput(
                retailerToken = retailerToken,
                cartToken = cartToken,
                brandCarts = listOf(brandCart),
                brandPromoCollections = mapOf(),
                picks = mapOf(
                    MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to pick,
                    TOUCHED_3_TO_14_DAYS_PROMO_FIRST to pick,
                ),
                shownCandidate = pick,
                nudgeReturned = false,
                requestedAt = REQUESTED_AT,
            ),
        )
    }

    @Test
    fun `records the faire source pick when the faire source nudge cannot be built`() {
        val olderBrandCart = brandCart(
            brandToken = Token.generate(),
            lastUpdatedByRetailerAt = 100L,
            fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
        )
        val newerBrandCart = brandCart(fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
        val validatedRequest = mockk<ValidatedGetCartRequest>()
        val cartData = CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = listOf(),
            brandCarts = listOf(olderBrandCart, newerBrandCart),
            brands = mapOf(),
            products = mapOf(),
            productOptions = mapOf(),
        )
        every { settings.get(any<RetailerSessionData>(), FS_ABANDONED_CART_NUDGE_260617) } returns true
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken) } returns true
        every { dataLoader.getFaireSourceNudgeDismissedAt(retailerToken) } returns null
        every { dataLoader.getAbandonedBrandCartCandidates(cartToken) } returns listOf(
            BrandCartWithoutItemsField(brandCart = olderBrandCart),
            BrandCartWithoutItemsField(brandCart = newerBrandCart),
        )
        every { getCartRequestValidator.validateBrandCartsRequest(cartToken, any(), retailerToken) } returns validatedRequest
        every { cartDataFetcher.getCartData(retailer, validatedRequest) } returns cartData
        every { cartsNudgeHelper.getFaireSourceCartNudgeInfo(retailer, any(), cartData) } returns null

        val result = manager.getAbandonedBrandCartNudge(request())

        assertThat(result).isNull()
        val pick = FaireSourceCandidate(constituentCarts = listOf(olderBrandCart, newerBrandCart), priority = 200L)

        assertThat(loggedInputs).containsExactly(
            AbandonedBrandCartNudgeLogInput(
                retailerToken = retailerToken,
                cartToken = cartToken,
                brandCarts = listOf(olderBrandCart, newerBrandCart),
                brandPromoCollections = mapOf(),
                picks = mapOf(
                    MOST_RECENTLY_TOUCHED_PROMO_24H_HEAD_START to pick,
                    TOUCHED_3_TO_14_DAYS_PROMO_FIRST to pick,
                ),
                shownCandidate = pick,
                nudgeReturned = false,
                requestedAt = REQUESTED_AT,
            ),
        )
    }

    @Test
    fun `returns null when brand cart was nudged after last retailer update`() {
        val brandCart = brandCart(lastUpdatedByRetailerAt = 100L, nudgeAcknowledgedAt = 200L)
        every {
            dataLoader.getAbandonedBrandCartCandidates(cartToken)
        } returns listOf(BrandCartWithoutItemsField(brandCart = brandCart))

        val result = manager.getAbandonedBrandCartNudge(request())

        assertThat(result).isNull()
    }

    @Test
    fun `returns brand cart again after retailer updates cart after nudge acknowledgement`() {
        val brandCart = brandCart(lastUpdatedByRetailerAt = 300L, nudgeAcknowledgedAt = 200L)
        stubHydratedBrandCart(brandCart)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(brandToken.id)
    }

    @Test
    fun `selects most recently updated brand cart when multiple candidates exist`() {
        val olderBrandToken = Token.generate<BRAND>()
        val olderBrandCart = brandCart(
            brandToken = olderBrandToken,
            lastUpdatedByRetailerAt = 100L,
        )
        val newerBrandCart = brandCart(lastUpdatedByRetailerAt = 200L)
        stubHydratedBrandCart(
            brandCart = newerBrandCart,
            abandonedBrandCartCandidates = listOf(
                BrandCartWithoutItemsField(brandCart = olderBrandCart),
                BrandCartWithoutItemsField(brandCart = newerBrandCart),
            ),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(brandToken.id)
    }

    @Test
    fun `promo brand cart wins over more recently updated non-promo brand cart within boost window`() {
        val promoBrandToken = Token.generate<BRAND>()
        val promoBrandCart = brandCart(brandToken = promoBrandToken, lastUpdatedByRetailerAt = 100L)
        val nonPromoBrandCart = brandCart(lastUpdatedByRetailerAt = 200L)
        every {
            brandPromoCollectionFetcher.batchGetCatalogPromoCollectionsForRetailer(retailerToken, any())
        } returns mapOf(promoBrandToken to listOf(BrandPromoCollection()))
        stubHydratedBrandCart(
            brandCart = promoBrandCart,
            abandonedBrandCartCandidates = listOf(
                BrandCartWithoutItemsField(brandCart = promoBrandCart),
                BrandCartWithoutItemsField(brandCart = nonPromoBrandCart),
            ),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.brandToken).isEqualTo(promoBrandToken.id)
    }

    @Test
    fun `uses first promo display text from calculator`() {
        val brandCart = brandCart()
        stubHydratedBrandCart(
            brandCart = brandCart,
            hasInsiderFreeShipping = true,
            promoDescriptions = listOf(
                AbandonedCartPromoDisplayText("12% off"),
            ),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.promotionDescription).isEqualTo("12% off")
    }

    @Test
    fun `sets showTopShopBadge from brand data`() {
        val brandCart = brandCart()
        stubHydratedBrandCart(
            brandCart = brandCart,
            isCurrentlyTopShop = true,
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.showTopShopBadge).isTrue()
    }

    @Test
    fun `sets shouldShowVerticalImagery from the brand shop preference`() {
        val brandCart = brandCart()
        stubHydratedBrandCart(
            brandCart = brandCart,
            shouldShowVerticalImagery = true,
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.shouldShowVerticalImagery).isTrue()
    }

    @Test
    fun `defaults shouldShowVerticalImagery to false when the brand has no shop preference`() {
        val brandCart = brandCart()
        stubHydratedBrandCart(brandCart = brandCart)
        every { showVerticalImageryProducer.produces(setOf(brandToken)) } returns mapOf()

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.shouldShowVerticalImagery).isFalse()
    }

    @Test
    fun `sets insider label when retailer has active insider membership and brand benefits`() {
        val brandCart = brandCart()
        retailer = CartRetailerFixture.create(
            token = retailerToken,
            cartToken = cartToken,
            insiderMemberships = listOf(
                LeanMembership(
                    token = Token.generate<MEMBERSHIP>(),
                    state = Membership.State.ACTIVE,
                    active = true,
                    type = Membership.Type.SELECT,
                    membershipVersion = 1L,
                    currentPeriodStartAt = 1L,
                    currentPeriodEndAt = 2L,
                    createdAt = 1L,
                    membershipBenefit = MembershipBenefit(),
                ),
            ),
        )
        stubHydratedBrandCart(
            brandCart = brandCart,
            insiderBenefits = ApplicableMembershipBenefitsFixture.create(),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.insiderLabel!!.text).isEqualTo("Free shipping")
    }

    @Test
    fun `insider label is null when brand has no insider benefits`() {
        val brandCart = brandCart()
        retailer = CartRetailerFixture.create(
            token = retailerToken,
            cartToken = cartToken,
            insiderMemberships = listOf(
                LeanMembership(
                    token = Token.generate<MEMBERSHIP>(),
                    state = Membership.State.ACTIVE,
                    active = true,
                    type = Membership.Type.SELECT,
                    membershipVersion = 1L,
                    currentPeriodStartAt = 1L,
                    currentPeriodEndAt = 2L,
                    createdAt = 1L,
                    membershipBenefit = MembershipBenefit(),
                ),
            ),
        )
        stubHydratedBrandCart(
            brandCart = brandCart,
            insiderBenefits = ApplicableMembershipBenefits(benefits = listOf()),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.insiderLabel).isNull()
    }

    @Test
    fun `isFaireSource is true for launch benefits brand and eligible retailer`() {
        val brandCart = brandCart(fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken) } returns true
        stubHydratedBrandCart(brandCart = brandCart)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.isFaireSource).isTrue()
        assertThat(result.faireSourceLabel).isEqualTo(FaireSourceLabelProvider.generateFaireSourceLabel())
    }

    @Test
    fun `isFaireSource is false for non-launch-benefits brand`() {
        val brandCart = brandCart()
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken) } returns true
        stubHydratedBrandCart(brandCart = brandCart)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.isFaireSource).isFalse()
        assertThat(result.faireSourceLabel).isNull()
    }

    @ParameterizedTest
    @ValueSource(booleans = [true, false])
    fun `isFaireSource reflects faire source eligibility for launch benefits brand`(isEligible: Boolean) {
        val brandCart = brandCart(fulfilledByFaireBenefitsType = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS)
        every {
            faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken)
        } returns isEligible
        stubHydratedBrandCart(brandCart = brandCart)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.isFaireSource).isEqualTo(isEligible)
        assertThat(result.faireSourceLabel).isEqualTo(
            if (isEligible) {
                FaireSourceLabelProvider.generateFaireSourceLabel()
            } else {
                null
            },
        )
    }

    @Test
    fun `nux out of treatment returns no title or insider messages`() {
        val brandCart = brandCart()
        stubHydratedBrandCart(brandCart = brandCart)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.title).isNull()
        assertThat(result.insiderInformationMessages).isEmpty()
    }

    @Test
    fun `nux trial insider on eligible brand returns trial title and unlocked message`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { settings.get(INSIDER_TITLE_COLOR) } returns "36676A"
        every { coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(any()) } returns true
        every { coreInsiderNuxService.getInsiderExperienceState(retailerToken, any()) } returns
            InsiderExperienceState.TRIAL
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns true
        }
        val nuxMessage = InformationMessage(
            title = "Free shipping unlocked with Insider",
            backgroundColor = "F2F5F5",
        )
        every {
            insiderNuxToastMessageGenerator.buildNuxToastMessages(any(), any(), any(), any(), any())
        } returns mapOf(brandToken to nuxMessage)
        val brandCart = brandCart()
        stubHydratedBrandCart(
            brandCart = brandCart,
            insiderBenefits = ApplicableMembershipBenefitsFixture.create(),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.title).isEqualTo("Keep shopping for free shipping")
        val message = result.insiderInformationMessages.single()
        with(message) {
            assertThat(title).isEqualTo("Free shipping unlocked with Insider")
            assertThat(titleColor).isEqualTo("36676A")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
        }
        val expectedTitle = message.title
        with(message.banner!!) {
            assertThat(label).isEqualTo(expectedTitle)
            assertThat(actionOnClick).isEmpty()
        }
    }

    @Test
    fun `nux evergreen insider on eligible brand returns keep shopping title and unlocked message`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { settings.get(INSIDER_TITLE_COLOR) } returns "36676A"
        every { coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(any()) } returns true
        every { coreInsiderNuxService.getInsiderExperienceState(retailerToken, any()) } returns
            InsiderExperienceState.EVERGREEN
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { isMobileApp } returns true
        }
        val nuxMessage = InformationMessage(
            title = "Free shipping unlocked",
            backgroundColor = "F2F5F5",
        )
        every {
            insiderNuxToastMessageGenerator.buildNuxToastMessages(any(), any(), any(), any(), any())
        } returns mapOf(brandToken to nuxMessage)
        val brandCart = brandCart()
        stubHydratedBrandCart(
            brandCart = brandCart,
            insiderBenefits = ApplicableMembershipBenefitsFixture.create(),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.title).isEqualTo("Keep shopping this brand?")
        with(result.insiderInformationMessages.single()) {
            assertThat(title).isEqualTo("Free shipping unlocked")
            assertThat(titleColor).isEqualTo("36676A")
            assertThat(backgroundColor).isEqualTo("F2F5F5")
        }
    }

    @Test
    fun `nux evergreen insider on non-insider brand returns keep shopping title and no message`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(any()) } returns true
        every { coreInsiderNuxService.getInsiderExperienceState(retailerToken, any()) } returns
            InsiderExperienceState.EVERGREEN
        every {
            insiderNuxToastMessageGenerator.buildNuxToastMessages(any(), any(), any(), any(), any())
        } returns mapOf()
        retailer = CartRetailerFixture.create(
            token = retailerToken,
            cartToken = cartToken,
            insiderMemberships = listOf(
                LeanMembership(
                    token = Token.generate<MEMBERSHIP>(),
                    state = Membership.State.ACTIVE,
                    active = true,
                    type = Membership.Type.SELECT,
                    membershipVersion = 1L,
                    currentPeriodStartAt = 1L,
                    currentPeriodEndAt = 2L,
                    createdAt = 1L,
                    membershipBenefit = MembershipBenefit(),
                ),
            ),
        )
        val brandCart = brandCart()
        stubHydratedBrandCart(
            brandCart = brandCart,
            insiderBenefits = ApplicableMembershipBenefits(benefits = listOf()),
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.title).isEqualTo("Keep shopping this brand?")
        assertThat(result.insiderInformationMessages).isEmpty()
    }

    @Test
    fun `nux unenrolled retailer in treatment returns keep shopping title and no message`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(any()) } returns false
        every { coreInsiderNuxService.getInsiderExperienceState(retailerToken, any()) } returns
            InsiderExperienceState.UNENROLLED
        every {
            insiderNuxToastMessageGenerator.buildNuxToastMessages(any(), any(), any(), any(), any())
        } returns mapOf()
        val brandCart = brandCart()
        stubHydratedBrandCart(brandCart = brandCart)

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        assertThat(result.title).isEqualTo("Keep shopping this brand?")
        assertThat(result.insiderInformationMessages).isEmpty()
    }

    @Test
    fun `nux message counts the above-minimum total once the featured shipment is above minimum`() {
        every { settings.get(any<RetailerSessionData>(), INSIDER_NUX_XP_260508) } returns true
        every { coreInsiderNuxService.isEnrolledOnOrAfterNuxLaunch(any()) } returns true
        every { coreInsiderNuxService.getInsiderExperienceState(retailerToken, any()) } returns
            InsiderExperienceState.EVERGREEN
        val nuxMessage = InformationMessage(title = "Add $50 for free shipping")
        every {
            insiderNuxToastMessageGenerator.buildNuxToastMessages(any(), any(), any(), any(), any())
        } returns mapOf()
        every {
            insiderNuxToastMessageGenerator.buildNuxToastMessages(
                experienceState = any(),
                applicableInsiderBenefits = any(),
                brandToItemTotal = mapOf(brandToken to moneyOf(250_00L, USD)),
                brandsOverBrandMinimum = mapOf(brandToken to true),
                currencyUnit = any(),
            )
        } returns mapOf(brandToken to nuxMessage)
        val featuredItem = CartItemFixture.create(brandToken = brandToken)
        stubHydratedBrandCart(
            brandCart = brandCart(),
            cartItems = listOf(featuredItem),
            insiderBenefits = ApplicableMembershipBenefitsFixture.create(),
            nudgeInfo = { brandStats ->
                featuredNudgeInfo(
                    brandStats = brandStats,
                    cartItems = listOf(featuredItem),
                    total = moneyOf(150_00L, USD),
                    amountBelowMinimum = moneyOf(-50_00L, USD),
                    checkoutTotal = moneyOf(250_00L, USD),
                )
            },
        )

        val result = manager.getAbandonedBrandCartNudge(request()) as AbandonedBrandCartNudge

        val message = result.insiderInformationMessages.single()
        assertThat(message.copy(banner = null)).isEqualTo(nuxMessage)
        with(message.banner!!) {
            assertThat(label).isEqualTo(nuxMessage.title)
            assertThat(actionOnClick).isEmpty()
        }
    }

    @ParameterizedTest
    @CsvSource(
        "25000, -15000, Your cart is waiting for checkout",
        "6000, 4000, Pick up where you left off",
    )
    fun `nudge describes the featured shipment`(totalCents: Long, amountBelowMinimumCents: Long, expectedTitle: String) {
        val featuredItem = CartItemFixture.create(brandToken = brandToken)
        val otherItem = CartItemFixture.create(brandToken = brandToken)
        val featuredImage = Image(url = "https://cdn.faire.com/featured.jpg")
        stubHydratedBrandCart(
            brandCart = brandCart(),
            cartItems = listOf(featuredItem, otherItem),
            products = productsWithImages(featuredItem to featuredImage, otherItem to Image(url = "https://cdn.faire.com/other.jpg")),
            nudgeInfo = { brandStats ->
                featuredNudgeInfo(
                    brandStats = brandStats,
                    cartItems = listOf(featuredItem),
                    total = moneyOf(totalCents, USD),
                    amountBelowMinimum = moneyOf(amountBelowMinimumCents, USD),
                )
            },
        )

        val nudge = manager.getAbandonedBrandCartNudge(request())

        with(nudge.toAbandonedCartNudgeV2Response()) {
            assertThat(brandCartTotal).isEqualToUSD(totalCents)
            assertThat(brandMinimum).isEqualToUSD(100_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(amountBelowMinimumCents)
            assertThat(brandCartSize).isEqualTo(1)
            assertThat(brandCartItemImages).containsExactly(featuredImage)
            assertThat(featuredShipmentLabel).isEqualTo("Shipment 1 of 2")
        }
        with(nudge.toAbandonedBrandCartNudgeV3Response().brandCartNudge!!) {
            assertThat(total).isEqualToUSD(totalCents)
            assertThat(minimum).isEqualToUSD(100_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(amountBelowMinimumCents)
            assertThat(cartSize).isEqualTo(1)
            assertThat(cartItemImages).containsExactly(featuredImage)
            assertThat(featuredShipmentLabel).isEqualTo("Shipment 1 of 2")
            assertThat(title).isEqualTo(expectedTitle)
        }
    }

    @Test
    fun `nudge describes the whole brand cart for an opted-out brand`() {
        val cartItems = listOf(CartItemFixture.create(brandToken = brandToken), CartItemFixture.create(brandToken = brandToken))
        val images = listOf(Image(url = "https://cdn.faire.com/1.jpg"), Image(url = "https://cdn.faire.com/2.jpg"))
        stubHydratedBrandCart(
            brandCart = brandCart(),
            cartItems = cartItems,
            products = productsWithImages(*cartItems.zip(images).toTypedArray()),
        )

        val nudge = manager.getAbandonedBrandCartNudge(request())

        with(nudge.toAbandonedCartNudgeV2Response()) {
            assertThat(brandCartTotal).isEqualToUSD(75_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(25_00L)
            assertThat(brandCartItemImages).containsExactlyElementsOf(images)
            assertThat(featuredShipmentLabel).isNull()
        }
        with(nudge.toAbandonedBrandCartNudgeV3Response().brandCartNudge!!) {
            assertThat(total).isEqualToUSD(75_00L)
            assertThat(cartItemImages).containsExactlyElementsOf(images)
            assertThat(featuredShipmentLabel).isNull()
            assertThat(title).isEqualTo("Pick up where you left off")
        }
    }

    private fun request(): GetAbandonedBrandCartNudgeRequest {
        return GetAbandonedBrandCartNudgeRequest(cartToken = cartToken.id)
    }

    private fun featuredNudgeInfo(
        brandStats: BrandStats,
        cartItems: List<CartItem>,
        total: FaireMoney,
        amountBelowMinimum: FaireMoney,
        checkoutTotal: FaireMoney = total,
        label: String = "Shipment 1 of 2",
    ): CartsNudgeHelper.CartNudgeInfo {
        return CartsNudgeHelper.CartNudgeInfo(
            brandStats = brandStats,
            shipment = NudgeShipmentResolver.NudgeShipment(
                total = total,
                amountBelowMinimum = amountBelowMinimum,
                checkoutTotal = checkoutTotal,
                cartItems = cartItems,
                label = label,
            ),
            brandCartSize = cartItems.size,
        )
    }

    private fun productsWithImages(
        vararg imageByCartItem: Pair<CartItem, Image>,
    ): Map<Token<PRODUCT>, CartProductForCartRetrieval> {
        return imageByCartItem.associate { (cartItem, image) ->
            val productToken = cartItem.productToken!!.toToken<PRODUCT>()
            productToken to CartProductForCartRetrievalFixture.create(
                token = productToken,
                brandToken = brandToken,
                bestImage = image,
            )
        }
    }

    private fun brandCart(
        brandToken: Token<BRAND> = this.brandToken,
        lastUpdatedByRetailerAt: Long = 200L,
        nudgeAcknowledgedAt: Long? = null,
        fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType? = null,
    ): BrandCart {
        return BrandCartFixture.create(
            brandToken = brandToken,
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
            fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
        ).copy(nudgeAcknowledgedAt = nudgeAcknowledgedAt)
    }

    private fun stubPrioritizationArm(isTreatment: Boolean) {
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), ABANDONED_BRAND_CART_NUDGE_PRIORITIZATION_261201)
        } returns isTreatment
    }

    private fun stubOneDayAndFiveDaysAgoBrandCarts() {
        val abandonedBrandCartCandidates = listOf(
            BrandCartWithoutItemsField(brandCart = oneDayAgoBrandCart),
            BrandCartWithoutItemsField(brandCart = fiveDaysAgoBrandCart),
        )
        stubHydratedBrandCart(brandCart = fiveDaysAgoBrandCart, abandonedBrandCartCandidates = abandonedBrandCartCandidates)
        stubHydratedBrandCart(brandCart = oneDayAgoBrandCart, abandonedBrandCartCandidates = abandonedBrandCartCandidates)
    }

    private fun oneDayAgoCandidate(): BrandCandidate =
        BrandCandidate(brandCart = oneDayAgoBrandCart, priority = oneDayAgoBrandCart.lastUpdatedByRetailerAt!!)

    private fun fiveDaysAgoCandidate(): BrandCandidate =
        BrandCandidate(brandCart = fiveDaysAgoBrandCart, priority = fiveDaysAgoBrandCart.lastUpdatedByRetailerAt!!)

    private fun stubHydratedBrandCart(
        brandCart: BrandCart,
        abandonedBrandCartCandidates: List<BrandCartWithoutItemsField> =
            listOf(BrandCartWithoutItemsField(brandCart = brandCart)),
        insiderBenefits: ApplicableMembershipBenefits = ApplicableMembershipBenefits(benefits = listOf()),
        promoDescriptions: List<AbandonedCartPromoDisplayText> = listOf(),
        hasInsiderFreeShipping: Boolean = false,
        isCurrentlyTopShop: Boolean = false,
        shouldShowVerticalImagery: Boolean = false,
        cartItems: List<CartItem> = listOf(),
        products: Map<Token<PRODUCT>, CartProductForCartRetrieval> = mapOf(),
        nudgeInfo: (BrandStats) -> CartsNudgeHelper.CartNudgeInfo = { brandStats ->
            CartsNudgeHelper.CartNudgeInfo(
                brandStats = brandStats,
                shipment = NudgeShipmentResolver.NudgeShipment(
                    total = brandStats.itemTotal,
                    amountBelowMinimum = brandStats.amountBelowMinimum,
                    checkoutTotal = brandStats.itemTotal,
                    cartItems = cartItems,
                    label = null,
                ),
                brandCartSize = 1,
            )
        },
    ) {
        val selectedBrandToken = brandCart.brandToken!!.toToken<BRAND>()
        every { dataLoader.getAbandonedBrandCartCandidates(cartToken) } returns abandonedBrandCartCandidates
        val validatedRequest = mockk<ValidatedGetCartRequest>()
        every {
            getCartRequestValidator.validateBrandCartsRequest(cartToken, setOf(selectedBrandToken), retailerToken)
        } returns validatedRequest
        val brand = CartBrandFixture.create(token = selectedBrandToken).copy(isCurrentlyTopShop = isCurrentlyTopShop)
        val brandStats = BrandStatsFixture.create(brandToken = selectedBrandToken)
        val cartData = CartDataWithCartProduct(
            requestedShipDates = mapOf(),
            cartItems = cartItems,
            brandCarts = listOf(brandCart),
            brands = mapOf(selectedBrandToken to brand),
            products = products,
            productOptions = mapOf(),
        )
        every { cartDataFetcher.getCartData(retailer, validatedRequest) } returns cartData
        every {
            showVerticalImageryProducer.produces(setOf(selectedBrandToken))
        } returns mapOf(selectedBrandToken to shouldShowVerticalImagery)
        every {
            cartsNudgeHelper.getCartNudgeInfo(retailer, selectedBrandToken, cartData, sessionData)
        } returns nudgeInfo(brandStats)
        every {
            insiderBenefitService.getBenefitsByBrands(any(), any())
        } returns mapOf(selectedBrandToken to insiderBenefits)
        every { freeShippingStatusProducer.produces(any(), any()) } returns if (hasInsiderFreeShipping) {
            mapOf(
                selectedBrandToken to listOf(
                    FreeShippingStatusResponse.FreeShippingStatus(
                        reason = FreeShippingReason.SELECT_FREE_SHIPPING,
                    ),
                ),
            )
        } else {
            mapOf()
        }
        every {
            brandPromoStringCalculator.getAbandonedCartPromoDisplayTexts(
                brandToken = selectedBrandToken,
                retailer = any(),
                faireFundedPromos = any(),
                abandonedBrandCart = brandCart,
                hasInsiderFreeShipping = hasInsiderFreeShipping,
                hasFreeShippingForBrand = any(),
                brandStats = brandStats,
            )
        } returns promoDescriptions
    }
}
