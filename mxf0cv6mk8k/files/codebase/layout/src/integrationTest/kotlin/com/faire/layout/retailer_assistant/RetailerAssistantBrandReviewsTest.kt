package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.proto.data.RetailerAssistantBrand
import jakarta.inject.Inject
import misk.Action
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional
import javax.servlet.http.HttpServletRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantBrandReviewsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var service: RetailerAssistantProductsAndBrandsService

    @Test
    fun `exposes brandReviewCountByRating across below-bar, unbackfilled, zero-five-star, and backfilled brands`() {
        val belowBarBrand = testSetupHelper.createBrand()
        val unbackfilledBrand = testSetupHelper.createBrand()
        val zeroFiveStarBrand = testSetupHelper.createBrand()
        val fullBreakdownBrand = testSetupHelper.createBrand()

        val zeroFiveStarCounts = mapOf(1L to 1L, 4L to 2L)
        val fullBreakdownCounts = mapOf(1L to 1L, 2L to 2L, 3L to 1L, 4L to 3L, 5L to 4L)

        testSetupHelper.createBrandReviewSummary(
            brandToken = belowBarBrand.token,
            totalReviews = 2,
            overallRating = 5.0f,
            reviewCountByRating = mapOf(5L to 2L),
        )
        testSetupHelper.createBrandReviewSummary(
            brandToken = unbackfilledBrand.token,
            totalReviews = 4,
            overallRating = 4.2f,
            reviewCountByRating = null,
        )
        testSetupHelper.createBrandReviewSummary(
            brandToken = zeroFiveStarBrand.token,
            totalReviews = 3,
            overallRating = 3.0f,
            reviewCountByRating = zeroFiveStarCounts,
        )
        testSetupHelper.createBrandReviewSummary(
            brandToken = fullBreakdownBrand.token,
            totalReviews = 11,
            overallRating = 3.6f,
            reviewCountByRating = fullBreakdownCounts,
        )

        val response = fetch(
            brandTokens = setOf(
                belowBarBrand.token,
                unbackfilledBrand.token,
                zeroFiveStarBrand.token,
                fullBreakdownBrand.token,
            ),
        )

        with(response) {
            assertThat(brandsByToken.getValue(belowBarBrand.token.id).reviews).isNull()
            assertThat(brandsByToken.getValue(unbackfilledBrand.token.id).reviews).isEqualTo(
                RetailerAssistantBrand.Reviews(
                    brandOverallRating = 4.2f,
                    brandTotalReviews = 4,
                    brandReviewCountByRating = mapOf(),
                ),
            )
            assertThat(brandsByToken.getValue(zeroFiveStarBrand.token.id).reviews).isEqualTo(
                RetailerAssistantBrand.Reviews(
                    brandOverallRating = 3.0f,
                    brandTotalReviews = 3,
                    brandReviewCountByRating = zeroFiveStarCounts,
                ),
            )
            assertThat(brandsByToken.getValue(fullBreakdownBrand.token.id).reviews).isEqualTo(
                RetailerAssistantBrand.Reviews(
                    brandOverallRating = 3.6f,
                    brandTotalReviews = 11,
                    brandReviewCountByRating = fullBreakdownCounts,
                ),
            )
        }
    }

    private fun fetch(
        brandTokens: Set<Token<BRAND>>,
        retailerToken: Token<RETAILER> = testSetupHelper.createRetailer().token,
    ): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        val sessionData = sessionDataProvider.set(
            user = BasicUser(token = Token.generate<USER>().id),
            retailerToken = retailerToken,
        )
        val seedData = mapOf(
            keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
            seedMapEntry(Optional.empty<Action>()),
            seedMapEntry(Optional.of(sessionData)),
            seedMapEntry(Optional.empty<HttpServletRequest>()),
        )
        return actionScope.create(seedData).inScope {
            service.batchFetch(
                request = BatchFetchRetailerAssistantProductsAndBrandsRequest(
                    brandTokens = brandTokens.map { it.id },
                ),
                retailerToken = retailerToken,
            )
        }
    }
}
