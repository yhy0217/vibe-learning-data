package com.faire.carts.v2

import com.faire.api.ApiException
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest
import com.faire.carts.proto.AcknowledgeBrandCartNudgedRequest.NudgeType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.TestClock
import com.faire.events.EventRecorder
import com.faire.proto.data.RecordClientEventRequest
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimiter
import com.faire.ratelimit.RateLimiterFactory
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val NUDGE_REQUEST_ID = "0b6f5f8e-3c1a-4d5e-9f2b-7a8c9d0e1f23"
private const val MALFORMED_NUDGE_REQUEST_ID = "not-a-nudge-request-id"
private const val NUDGE_SHOWN_EVENT_KEY = "cart-abandoned_brand_cart_nudge_shown-view"

@TagProductArea(ProductArea.CART)
internal class AbandonedBrandCartNudgeManagerAcknowledgeUnitTest {
    private val cartToken = Token.generate<CART>()
    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    private val cartAuthChecker = mockk<CartAuthChecker>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val processor = mockk<AbandonedBrandCartNudgeManager.Processor>()
    private val rateLimiterFactory = mockk<RateLimiterFactory>()
    private val rateLimiter = mockk<RateLimiter>()
    private val eventRecorder = PeteCapturingEventRecorder()

    private lateinit var manager: AbandonedBrandCartNudgeManager

    @BeforeEach
    fun setUp() {
        every { cartAuthChecker.assertCartAccess(cartToken) } returns Unit
        every { sessionDataProvider.getOrThrow() } returns FakeRetailerSessionData(retailerToken = retailerToken)
        every { rateLimiterFactory.get(RateLimitConfiguration.SHOW_ABANDONED_BRAND_CART_PER_NUDGE) } returns rateLimiter
        every { rateLimiter.tryAcquire(retailerToken) } returns true

        manager = AbandonedBrandCartNudgeManager(
            cartDataFetcher = mockk(),
            brandPromoCollectionFetcher = mockk(),
            cartAuthChecker = cartAuthChecker,
            actionScopedCartRetailer = mockk(),
            sessionDataProvider = sessionDataProvider,
            dataLoader = mockk(),
            processor = processor,
            insiderBenefitService = mockk(),
            brandPromoStringCalculator = mockk(),
            rateLimiterFactory = rateLimiterFactory,
            faireFundedPromoService = mockk(),
            getCartRequestValidator = mockk(),
            freeShippingStatusProducer = mockk(),
            cartsNudgeHelper = mockk(),
            faireFulfillmentEligibilityChecker = mockk(),
            settings = mockk(),
            coreInsiderNuxService = mockk(),
            insiderNuxToastMessageGenerator = mockk(),
            stringTranslator = FakeEnglishStringTranslator(),
            retailerFaireSourceNudgeDismissalService = mockk(relaxed = true),
            actionScopedRequestInformation = mockk(),
            faireSourceMinimumOrderAmountResolver = mockk(),
            moneyChanger = mockk(),
            faireSourceInsiderMessagingHelper = mockk(),
            showVerticalImageryProducer = mockk(),
            nudgeRequestLogger = mockk(),
            eventRecorder = eventRecorder,
            clock = TestClock(),
            trafficChecker = mockk(),
            bannerFactory = mockk(),
        )
    }

    @Test
    fun `acknowledge brand cart nudged throws when processor cannot find brand cart`() {
        every { processor.acknowledgeBrandCartNudged(cartToken, brandToken) } returns false

        assertThatThrownBy {
            manager.acknowledgeBrandCartNudged(
                cartToken = cartToken,
                request = AcknowledgeBrandCartNudgedRequest(brandToken = brandToken.id),
            )
        }.isNotFound("Could not find matching brand cart")
    }

    @Test
    fun `acknowledge brand cart nudged throws unauthorized when caller does not own cart`() {
        every { cartAuthChecker.assertCartAccess(cartToken) } throws ApiException.unauthorized()

        assertThatThrownBy {
            manager.acknowledgeBrandCartNudged(
                cartToken = cartToken,
                request = AcknowledgeBrandCartNudgedRequest(brandToken = brandToken.id),
            )
        }.isUnauthorized()
    }

    @Test
    fun `acknowledging a shown brand nudge with a request id records the shown event`() {
        every { processor.acknowledgeBrandCartNudged(cartToken, brandToken) } returns true

        manager.acknowledgeBrandCartNudged(
            cartToken = cartToken,
            request = AcknowledgeBrandCartNudgedRequest(
                brandToken = brandToken.id,
                nudgeType = NudgeType.BRAND,
                nudgeRequestId = NUDGE_REQUEST_ID,
            ),
        )

        assertThat(eventRecorder.serverEvents).containsExactly(
            RecordClientEventRequest(
                eventKey = NUDGE_SHOWN_EVENT_KEY,
                parameterTokens = listOf(NUDGE_REQUEST_ID, NudgeType.BRAND.name, brandToken.id),
            ),
        )
    }

    @Test
    fun `acknowledging a shown faire source nudge with a request id records the shown event`() {
        manager.acknowledgeBrandCartNudged(
            cartToken = cartToken,
            request = AcknowledgeBrandCartNudgedRequest(
                nudgeType = NudgeType.FAIRE_SOURCE,
                nudgeRequestId = NUDGE_REQUEST_ID,
            ),
        )

        assertThat(eventRecorder.serverEvents).containsExactly(
            RecordClientEventRequest(
                eventKey = NUDGE_SHOWN_EVENT_KEY,
                parameterTokens = listOf(NUDGE_REQUEST_ID, NudgeType.FAIRE_SOURCE.name, ""),
            ),
        )
    }

    @Test
    fun `acknowledging a shown nudge without a request id records no shown event`() {
        every { processor.acknowledgeBrandCartNudged(cartToken, brandToken) } returns true

        manager.acknowledgeBrandCartNudged(
            cartToken = cartToken,
            request = AcknowledgeBrandCartNudgedRequest(brandToken = brandToken.id, nudgeType = NudgeType.BRAND),
        )

        assertThat(eventRecorder.serverEvents).isEmpty()
    }

    @Test
    fun `acknowledging a shown nudge with a malformed request id records no shown event`() {
        every { processor.acknowledgeBrandCartNudged(cartToken, brandToken) } returns true

        manager.acknowledgeBrandCartNudged(
            cartToken = cartToken,
            request = AcknowledgeBrandCartNudgedRequest(
                brandToken = brandToken.id,
                nudgeType = NudgeType.BRAND,
                nudgeRequestId = MALFORMED_NUDGE_REQUEST_ID,
            ),
        )

        assertThat(eventRecorder.serverEvents).isEmpty()
    }

    @Test
    fun `acknowledging a nudge for a missing brand cart records no shown event`() {
        every { processor.acknowledgeBrandCartNudged(cartToken, brandToken) } returns false

        assertThatThrownBy {
            manager.acknowledgeBrandCartNudged(
                cartToken = cartToken,
                request = AcknowledgeBrandCartNudgedRequest(brandToken = brandToken.id, nudgeRequestId = NUDGE_REQUEST_ID),
            )
        }.isNotFound("Could not find matching brand cart")
        assertThat(eventRecorder.serverEvents).isEmpty()
    }
}

private class PeteCapturingEventRecorder : EventRecorder by mockk() {
    val serverEvents = mutableListOf<RecordClientEventRequest>()

    override fun recordPeteEvent(
        sessionData: SessionData,
        request: RecordClientEventRequest,
        clientInitiated: Boolean,
    ): Boolean {
        serverEvents += request
        return true
    }
}
