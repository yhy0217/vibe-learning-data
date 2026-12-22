package com.faire.carts.retailer_engagement_signals

import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_SEARCH
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.BRAND_VIEW
import com.faire.carts.retailer_engagement_signals.RetailerEngagementActionType.PRODUCT_VIEW
import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class RetailerEngagementSignalsDynamoProviderTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var provider: RetailerEngagementSignalsDynamoProvider

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var clock: TestClock

    private val now get() = clock.currentDateTime()

    private val brandToken = Token.generate<BRAND>()
    private val cartToken = Token.generate<CART>()

    @Test
    fun `getNewestOccurredAtByRetailer returns each retailer's newest last_occurred_at within the window`() {
        val retailerToken = Token.generate<RETAILER>()
        val otherRetailerToken = Token.generate<RETAILER>()

        dataProviderTester.insertIntoDynamo(
            provider,
            mapOf(
                RetailerEngagementSignalKey(retailerToken, PRODUCT_VIEW, "product-1") to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = true,
                        interactionCount = 3L,
                        lastOccurredAt = now.minusHours(2),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
                RetailerEngagementSignalKey(retailerToken, BRAND_VIEW, brandToken.id) to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = false,
                        interactionCount = 1L,
                        lastOccurredAt = now.minusHours(1),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
                RetailerEngagementSignalKey(otherRetailerToken, BRAND_SEARCH, brandToken.id) to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = false,
                        interactionCount = 1L,
                        lastOccurredAt = now.minusHours(3),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
            ),
        )

        val newestByRetailer = provider.getNewestOccurredAtByRetailer(DateTimeRange(now.minusHours(8), now))

        assertThat(newestByRetailer.mapValues { it.value.millis }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                retailerToken to now.minusHours(1).millis,
                otherRetailerToken to now.minusHours(3).millis,
            ),
        )
    }

    @Test
    fun `getNewestOccurredAtByRetailer excludes rows whose last_occurred_at is outside the window`() {
        val retailerToken = Token.generate<RETAILER>()

        dataProviderTester.insertIntoDynamo(
            provider,
            mapOf(
                RetailerEngagementSignalKey(retailerToken, BRAND_SEARCH, "brand-789") to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = false,
                        interactionCount = 1L,
                        lastOccurredAt = now.minusHours(9),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
            ),
        )

        assertThat(provider.getNewestOccurredAtByRetailer(DateTimeRange(now.minusHours(8), now))).isEmpty()
    }

    @Test
    fun `getCandidatesForRetailer returns every row for that retailer, keyed by action type and entity`() {
        val retailerToken = Token.generate<RETAILER>()
        val productToken = "product-123"

        dataProviderTester.insertIntoDynamo(
            provider,
            mapOf(
                RetailerEngagementSignalKey(retailerToken, PRODUCT_VIEW, productToken) to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = true,
                        interactionCount = 3L,
                        lastOccurredAt = now.minusHours(1),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
                RetailerEngagementSignalKey(retailerToken, BRAND_VIEW, brandToken.id) to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = false,
                        interactionCount = 1L,
                        lastOccurredAt = now.minusHours(20),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
                RetailerEngagementSignalKey(retailerToken, BRAND_SEARCH, brandToken.id) to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = false,
                        interactionCount = 1L,
                        lastOccurredAt = now.minusHours(2),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
                RetailerEngagementSignalKey(Token.generate<RETAILER>(), PRODUCT_VIEW, productToken) to
                    RetailerEngagementSignalValue(
                        isRepeatInteraction = false,
                        interactionCount = 1L,
                        lastOccurredAt = now.minusHours(1),
                        brandToken = brandToken,
                        cartToken = cartToken,
                    ),
            ),
        )

        val candidates = provider.getCandidatesForRetailer(retailerToken)

        assertThat(candidates.map { it.actionType }).containsExactlyInAnyOrder(PRODUCT_VIEW, BRAND_VIEW, BRAND_SEARCH)
        val productCandidate = candidates.single { it.actionType == PRODUCT_VIEW }
        assertThat(productCandidate.retailerToken).isEqualTo(retailerToken)
        assertThat(productCandidate.entityToken).isEqualTo(productToken)
        assertThat(productCandidate.isRepeatInteraction).isTrue()
        assertThat(productCandidate.interactionCount).isEqualTo(3L)
        assertThat(productCandidate.lastOccurredAt.millis).isEqualTo(now.minusHours(1).millis)
        assertThat(productCandidate.brandToken).isEqualTo(brandToken)
        assertThat(productCandidate.cartToken).isEqualTo(cartToken)
        assertThat(candidates.single { it.actionType == BRAND_VIEW }.entityToken).isEqualTo(brandToken.id)
    }
}
