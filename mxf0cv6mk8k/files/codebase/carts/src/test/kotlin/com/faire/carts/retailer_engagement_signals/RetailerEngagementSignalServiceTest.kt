package com.faire.carts.retailer_engagement_signals

import com.faire.carts.CartSetting.ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_SEARCH
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_VIEW
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.PRODUCT_VIEW
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.comms_planner.braze.eventsender.BrazeEnqueueResult
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class RetailerEngagementSignalServiceTest {
    private val clock = TestClock()
    private val provider = mockk<RetailerEngagementSignalsDynamoProvider>()
    private val cartReader = mockk<RetailerEngagementCartReader>()
    private val productViewSender = mockk<ProductViewEngagementBrazeEventSender>()
    private val brandViewSender = mockk<BrandViewEngagementBrazeEventSender>()
    private val brandSearchSender = mockk<BrandSearchEngagementBrazeEventSender>()
    private val jobPublisher = mockk<JobPublisher>()
    private val settings = mockk<Settings>()

    private val service = RetailerEngagementSignalService(
        retailerEngagementSignalsProvider = provider,
        cartReader = cartReader,
        productViewEngagementBrazeEventSender = productViewSender,
        brandViewEngagementBrazeEventSender = brandViewSender,
        brandSearchEngagementBrazeEventSender = brandSearchSender,
        jobPublisher = jobPublisher,
        settings = settings,
        clock = clock,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val cartToken = Token.generate<CART>()
    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()

    private val dueAt = clock.currentDateTime().minusMinutes(450)

    private val publishedBatches = mutableListOf<List<SendRetailerEngagementSignalBrazeEventsJob>>()
    private val publishedJobs get() = publishedBatches.flatten()
    private val loadedCarts = mutableListOf<Token<CART>>()
    private var cartContents = RetailerEngagementCartContents(
        productTokensByBrand = mapOf(brandToken to listOf(productToken)),
    )
    private val sentProductViews = mutableListOf<Pair<Token<RETAILER>, ProductViewEngagementEventParameters>>()
    private val sentBrandViews = mutableListOf<Pair<Token<RETAILER>, BrandViewEngagementEventParameters>>()
    private val sentBrandSearches = mutableListOf<Pair<Token<RETAILER>, BrandSearchEngagementEventParameters>>()

    @BeforeEach
    fun setUp() {
        every { cartReader.getCartContents(any()) } answers {
            loadedCarts.add(firstArg())
            cartContents
        }
        every { settings.get(any<Token<RETAILER>>(), ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002) } returns true
        every { settings.batchRead(any<Set<Token<RETAILER>>>(), ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002) } answers {
            firstArg<Set<Token<RETAILER>>>().associateWith { settings.get(it, ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002) }
        }
        every { jobPublisher.publishInBatch(any<List<SendRetailerEngagementSignalBrazeEventsJob>>()) } answers {
            publishedBatches.add(firstArg())
        }
        every { productViewSender.compileAndSendForRetailer(any(), any()) } answers {
            sentProductViews.add(firstArg<Token<RETAILER>>() to secondArg())
            BrazeEnqueueResult.ENQUEUED
        }
        every { brandViewSender.compileAndSendForRetailer(any(), any()) } answers {
            sentBrandViews.add(firstArg<Token<RETAILER>>() to secondArg())
            BrazeEnqueueResult.ENQUEUED
        }
        every { brandSearchSender.compileAndSendForRetailer(any(), any()) } answers {
            sentBrandSearches.add(firstArg<Token<RETAILER>>() to secondArg())
            BrazeEnqueueResult.ENQUEUED
        }
    }

    @Test
    fun `enqueueBrazeEvents publishes one job per retailer whose newest action is between 7 and 8 hours old`() {
        val otherRetailerToken = Token.generate<RETAILER>()
        every { provider.getNewestOccurredAtByRetailer(any()) } returns mapOf(
            retailerToken to dueAt,
            otherRetailerToken to dueAt.minusMinutes(20),
        )

        service.enqueueBrazeEvents()

        assertThat(publishedJobs).containsExactlyInAnyOrder(
            SendRetailerEngagementSignalBrazeEventsJob(retailerToken),
            SendRetailerEngagementSignalBrazeEventsJob(otherRetailerToken),
        )
    }

    @Test
    fun `enqueueBrazeEvents publishes jobs in batches of 100 retailers`() {
        val retailerTokens = List(101) { Token.generate<RETAILER>() }
        every { provider.getNewestOccurredAtByRetailer(any()) } returns retailerTokens.associateWith { dueAt }

        service.enqueueBrazeEvents()

        assertThat(publishedBatches.map { it.size }).containsExactly(100, 1)
        assertThat(publishedJobs.map { it.retailerToken }).containsExactlyElementsOf(retailerTokens)
    }

    @Test
    fun `enqueueBrazeEvents scans events from the last 8 hours`() {
        val scannedWindows = mutableListOf<DateTimeRange>()
        every { provider.getNewestOccurredAtByRetailer(any()) } answers {
            scannedWindows.add(firstArg())
            mapOf()
        }

        service.enqueueBrazeEvents()

        val now = clock.currentDateTime()
        assertThat(scannedWindows.map { it.startDate.millis to it.endDate.millis })
            .containsExactly(now.minusHours(8).millis to now.millis)
    }

    @Test
    fun `enqueueBrazeEvents holds back retailers whose newest action is less than 7 hours old`() {
        val activeRetailerToken = Token.generate<RETAILER>()
        every { provider.getNewestOccurredAtByRetailer(any()) } returns mapOf(
            retailerToken to dueAt,
            activeRetailerToken to clock.currentDateTime().minusHours(2),
        )

        service.enqueueBrazeEvents()

        assertThat(publishedJobs).containsExactly(SendRetailerEngagementSignalBrazeEventsJob(retailerToken))
    }

    @Test
    fun `enqueueBrazeEvents skips retailers the rollout setting is off for`() {
        every { settings.get(retailerToken, ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002) } returns false
        every { provider.getNewestOccurredAtByRetailer(any()) } returns mapOf(retailerToken to dueAt)

        service.enqueueBrazeEvents()

        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer sends a product view reminder when the product is in the cart`() {
        givenCandidates(candidate(PRODUCT_VIEW, productToken.id))

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentProductViews).containsExactly(
            retailerToken to ProductViewEngagementEventParameters(
                productToken = productToken,
                brandToken = brandToken,
                interactionCount = 4L,
                isRepeatInteraction = true,
            ),
        )
    }

    @Test
    fun `sendBrazeEventsForRetailer skips a product view when the product is no longer in the cart`() {
        cartContents = RetailerEngagementCartContents(productTokensByBrand = mapOf(brandToken to listOf()))

        givenCandidates(candidate(PRODUCT_VIEW, productToken.id))

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentProductViews).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer sends a brand view reminder when the brand has items in the cart`() {
        givenCandidates(candidate(BRAND_VIEW, brandToken.id))

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentBrandViews).containsExactly(
            retailerToken to BrandViewEngagementEventParameters(
                brandToken = brandToken,
                brandCartProductTokens = listOf(productToken),
                interactionCount = 4L,
                isRepeatInteraction = true,
            ),
        )
    }

    @Test
    fun `sendBrazeEventsForRetailer skips a brand view when the brand no longer has items in the cart`() {
        cartContents = RetailerEngagementCartContents(
            productTokensByBrand = mapOf(Token.generate<BRAND>() to listOf(productToken)),
        )

        givenCandidates(candidate(BRAND_VIEW, brandToken.id))

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentBrandViews).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer sends a brand search reminder when the brand has items in the cart`() {
        givenCandidates(candidate(BRAND_SEARCH, brandToken.id))

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentBrandSearches).containsExactly(
            retailerToken to BrandSearchEngagementEventParameters(
                brandToken = brandToken,
                brandCartProductTokens = listOf(productToken),
                interactionCount = 4L,
                isRepeatInteraction = true,
            ),
        )
    }

    @Test
    fun `sendBrazeEventsForRetailer skips a brand search when the brand no longer has items in the cart`() {
        cartContents = RetailerEngagementCartContents(
            productTokensByBrand = mapOf(Token.generate<BRAND>() to listOf(productToken)),
        )

        givenCandidates(candidate(BRAND_SEARCH, brandToken.id))

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentBrandSearches).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer sends only the top-ranked candidate`() {
        givenCandidates(
            candidate(PRODUCT_VIEW, productToken.id),
            candidate(BRAND_VIEW, brandToken.id),
            candidate(BRAND_SEARCH, brandToken.id),
        )

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentProductViews.map { it.second.productToken }).containsExactly(productToken)
        assertThat(sentBrandViews).isEmpty()
        assertThat(sentBrandSearches).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer falls back to the next candidate when the top one left the cart`() {
        val removedProductToken = Token.generate<PRODUCT>()

        givenCandidates(
            candidate(PRODUCT_VIEW, removedProductToken.id, lastOccurredAt = dueAt.plusMinutes(1)),
            candidate(PRODUCT_VIEW, productToken.id),
            candidate(BRAND_VIEW, brandToken.id),
        )

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(loadedCarts).containsExactly(cartToken)
        assertThat(sentProductViews.map { it.second.productToken }).containsExactly(productToken)
        assertThat(sentBrandViews).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer falls back to the next candidate when the top one was not enqueued`() {
        every { productViewSender.compileAndSendForRetailer(any(), any()) } returns BrazeEnqueueResult.RECIPIENT_NOT_FOUND

        givenCandidates(candidate(PRODUCT_VIEW, productToken.id), candidate(BRAND_VIEW, brandToken.id))

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentBrandViews.map { it.second.brandToken }).containsExactly(brandToken)
    }

    @Test
    fun `sendBrazeEventsForRetailer skips retailers the rollout setting was turned off for after enqueueing`() {
        every { settings.get(retailerToken, ENABLE_RETAILER_CART_ENGAGEMENT_SIGNALS_261002) } returns false

        givenCandidates(
            candidate(PRODUCT_VIEW, productToken.id),
            candidate(BRAND_VIEW, brandToken.id),
            candidate(BRAND_SEARCH, brandToken.id),
        )

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentProductViews).isEmpty()
        assertThat(sentBrandViews).isEmpty()
        assertThat(sentBrandSearches).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer skips retailers who acted again after their job was enqueued`() {
        givenCandidates(
            candidate(PRODUCT_VIEW, productToken.id),
            candidate(BRAND_SEARCH, brandToken.id, lastOccurredAt = clock.currentDateTime().minusMinutes(30)),
        )

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentProductViews).isEmpty()
        assertThat(sentBrandSearches).isEmpty()
    }

    @Test
    fun `sendBrazeEventsForRetailer ignores lingering rows from more than 8 hours before the newest action`() {
        val staleProductToken = Token.generate<PRODUCT>()
        cartContents = RetailerEngagementCartContents(
            productTokensByBrand = mapOf(brandToken to listOf(productToken, staleProductToken)),
        )
        givenCandidates(
            candidate(PRODUCT_VIEW, staleProductToken.id, lastOccurredAt = dueAt.minusHours(8).minusMillis(1)),
            candidate(BRAND_VIEW, brandToken.id),
        )

        service.sendBrazeEventsForRetailer(retailerToken)

        assertThat(sentProductViews).isEmpty()
        assertThat(sentBrandViews.map { it.second.brandToken }).containsExactly(brandToken)
    }

    private fun givenCandidates(vararg candidates: RetailerEngagementSignalCandidate) {
        every { provider.getCandidatesForRetailer(retailerToken) } returns candidates.toList()
    }

    private fun candidate(
        actionType: RetailerEngagementActionType,
        entityToken: String,
        lastOccurredAt: DateTime = dueAt,
    ): RetailerEngagementSignalCandidate = RetailerEngagementSignalCandidate(
        retailerToken = retailerToken,
        actionType = actionType,
        entityToken = entityToken,
        isRepeatInteraction = true,
        interactionCount = 4L,
        lastOccurredAt = lastOccurredAt,
        brandToken = brandToken,
        cartToken = cartToken,
    )
}
