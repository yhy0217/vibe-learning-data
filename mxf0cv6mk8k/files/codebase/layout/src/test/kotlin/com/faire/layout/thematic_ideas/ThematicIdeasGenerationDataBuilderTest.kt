package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesDynamoBackedDataProvider
import com.faire.retailers.pre_signup_activities.PreSignUpActivitiesV2DynamoBackedDataProvider
import com.faire.retailers.profile.RetailerProfile
import com.faire.retailers.profile.RetailerProfileFetcher
import com.faire.retailers.thematic_ideas.ThematicIdeasGenerationData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasGenerationDataBuilderTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val retailerProfileFetcher = mockk<RetailerProfileFetcher> {
        every { get(setOf(retailerToken)) } returns mapOf()
    }
    private val streamingSignalsFetcher = mockk<ThematicIdeasStreamingSignalsFetcher> {
        every { fetch(setOf(retailerToken)) } returns mapOf()
    }
    private val recentOrdersFetcher = mockk<ThematicIdeasRecentOrdersFetcher> {
        every { fetch(setOf(retailerToken)) } returns mapOf()
    }
    private val builder = ThematicIdeasGenerationDataBuilder(
        preSignUpActivitiesDynamoBackedDataProvider = mockk<PreSignUpActivitiesDynamoBackedDataProvider> {
            every { getPreSignUpActivities(setOf(retailerToken)) } returns mapOf()
        },
        preSignUpActivitiesV2DynamoBackedDataProvider = mockk<PreSignUpActivitiesV2DynamoBackedDataProvider> {
            every { getPreSignupActivitiesV2(setOf(retailerToken)) } returns mapOf()
        },
        retailerProfileFetcher = retailerProfileFetcher,
        streamingSignalsFetcher = streamingSignalsFetcher,
        recentOrdersFetcher = recentOrdersFetcher,
    )

    @ParameterizedTest
    @CsvSource(
        "4, 1, 1, 4, 0, 0",
        "2, 3, 1, 2, 2, 0",
        "1, 1, 3, 1, 1, 2",
        "0, 0, 5, 0, 0, 4",
    )
    fun `fills 4 product token slots from orders then carts then clicks`(
        orderCount: Int,
        cartCount: Int,
        clickCount: Int,
        expectedOrderCount: Int,
        expectedCartCount: Int,
        expectedClickCount: Int,
    ) {
        val orders = (1..orderCount).map { "o_$it" }
        val carts = (1..cartCount).map { "c_$it" }
        val clicks = (1..clickCount).map { "p_$it" }

        val data = build(orders = orders, carts = carts, clicks = clicks)

        assertThat(data.recentOrderedProductTokens).containsExactlyElementsOf(orders.take(expectedOrderCount))
        assertThat(data.recentCartedProductTokens).containsExactlyElementsOf(carts.take(expectedCartCount))
        assertThat(data.clickedProductTokens).containsExactlyElementsOf(clicks.take(expectedClickCount))
    }

    @Test
    fun `skips empty and already-selected product tokens, and passes search queries through`() {
        val data = build(
            orders = listOf("o_1"),
            carts = listOf("o_1", "", "c_1", "c_2"),
            clicks = listOf("o_1", "c_1", "", "p_click"),
        )

        assertThat(data.recentOrderedProductTokens).containsExactly("o_1")
        assertThat(data.recentCartedProductTokens).containsExactly("c_1", "c_2")
        assertThat(data.clickedProductTokens).containsExactly("p_click")
        assertThat(data.recentSearchQueries).containsExactly("candles")
    }

    @ParameterizedTest
    @CsvSource("clothing_store,,clothing_store,", ",gift_shop,gift_shop,", ",,,Boutique")
    fun `sends the style quiz store type only when there is no Google store type`(
        googleStoreType: String?,
        inferredGoogleStoreType: String?,
        expectedGoogleStoreType: String?,
        expectedStyleQuizStoreType: String?,
    ) {
        every { retailerProfileFetcher.get(setOf(retailerToken)) } returns mapOf(
            retailerToken to profile(
                styleQuizStoreType = "Boutique",
                googleStoreType = googleStoreType,
                inferredGoogleStoreType = inferredGoogleStoreType,
            ),
        )

        val data = build()

        assertThat(data.styleQuizStoreType).isEqualTo(expectedStyleQuizStoreType)
        assertThat(data.googleStoreType).isEqualTo(expectedGoogleStoreType)
    }

    private fun build(
        orders: List<String> = listOf(),
        carts: List<String> = listOf(),
        clicks: List<String> = listOf(),
    ): ThematicIdeasGenerationData {
        every { recentOrdersFetcher.fetch(setOf(retailerToken)) } returns mapOf(retailerToken to orders)
        every { streamingSignalsFetcher.fetch(setOf(retailerToken)) } returns mapOf(
            retailerToken to ThematicIdeasStreamingSignals(
                clickedProductTokens = clicks,
                searchQueries = listOf("candles"),
                cartedProductTokens = carts,
            ),
        )
        return builder.build(setOf(retailerToken), openingSoonTokens = setOf()).getValue(retailerToken)
    }

    private fun profile(
        styleQuizStoreType: String?,
        googleStoreType: String?,
        inferredGoogleStoreType: String?,
    ): RetailerProfile = RetailerProfile(
        retailerToken = retailerToken,
        language = null,
        styleQuizStoreType = styleQuizStoreType,
        googleStoreType = googleStoreType,
        inferredGoogleStoreType = inferredGoogleStoreType,
        businessType = null,
        basedInCountry = null,
        openingYear = null,
        openingMonth = null,
        earliestExpectedOpeningTimeMillis = null,
        latestExpectedOpeningTimeMillis = null,
        estimatedAnnualSalesMinUsd = null,
        estimatedAnnualSalesMaxUsd = null,
        retailerCurrency = null,
        openingInventoryBudgetMinMinor = null,
        openingInventoryBudgetMaxMinor = null,
        openingInventoryBudgetMinUsd = null,
        openingInventoryBudgetMaxUsd = null,
        isApparel = null,
        isUpmarket = null,
        isUpmarketPlus = null,
        hasActiveInsiderMembership = null,
        numberOfBrandOrders = null,
        updatedAt = null,
    )
}
