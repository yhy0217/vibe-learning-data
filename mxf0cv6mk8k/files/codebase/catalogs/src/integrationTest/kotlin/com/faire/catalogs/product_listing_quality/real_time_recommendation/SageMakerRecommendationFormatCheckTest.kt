package com.faire.catalogs.product_listing_quality.real_time_recommendation

import com.faire.api.isInstanceOf
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerRecommendationFormatCheck
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.SageMakerRecommendationFormatCheck.FormatCheckResult
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class SageMakerRecommendationFormatCheckTest {
    @MiskTestModule
    private val module = Modules.combine(TestCatalogsAppModule, TestDescriptionRecommendationModule)

    @Inject
    private lateinit var formatChecker: SageMakerRecommendationFormatCheck

    private val productToken = "p_product_token".toToken<PRODUCT>()

    @Test
    fun `test that the JSON output is parsed as intended`() {
        // This uses the special token to test with a response that came from the real SageMaker endpoint.
        val response = formatChecker.checkFormat(
            productToken = FakeSagemakerRecommendationFormatCheckEndpoint.SPECIAL_TOKEN_FOR_REAL_OUTPUT.toToken(),
            originalDescription = "original description",
            recommendedDescription = "recommended description",
        )
        assertThat(response).isInstanceOf<FormatCheckResult.PASS>()
        assertThat(response).isEqualTo(
            FormatCheckResult.PASS(FakeSagemakerRecommendationFormatCheckEndpoint.SPECIAL_DESCRIPTION_RESPONSE),
        )
    }

    @Test
    fun `test the normal passing case`() {
        assertThat(
            formatChecker.checkFormat(
                productToken = productToken,
                originalDescription = "original description",
                recommendedDescription = "recommended description",
            ),
        ).isEqualTo(FormatCheckResult.PASS("recommended description"))
    }

    @Test
    fun `test a cleaned description`() {
        assertThat(
            formatChecker.checkFormat(
                productToken = productToken,
                originalDescription = "original description",
                recommendedDescription = "Description: recommended",
            ),
        ).isEqualTo(FormatCheckResult.PASS("recommended"))
    }

    @Test
    fun `test the irrecoverably bad recommendation case`() {
        assertThat(
            formatChecker.checkFormat(
                productToken = productToken,
                originalDescription = "original description",
                recommendedDescription = "bad recommendation",
            ),
        ).isEqualTo(FormatCheckResult.FAIL)
    }
}
