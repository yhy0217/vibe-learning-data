package com.faire.catalogs.product_listing_quality.actions

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.endpoint.GetDescriptionGenerationStatusAction
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationCreationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusRequest
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class GetDescriptionGenerationStatusActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var action: GetDescriptionGenerationStatusAction

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var descriptionRecommendationService: DescriptionRecommendationService

    @Inject
    private lateinit var globalLock: GlobalLock

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        brandToken = brand.token
        val product = productBuilderProvider.get()
            .setDescription("A test product description")
            .build(brand)
        productToken = product.token!!.toToken()
    }

    @Test
    fun `returns GENERATING when product has active lock`() {
        val lockName = DescriptionRecommendationService.getLockNameForProduct(productToken)
        globalLock.tryAcquire(lockName, lockDurationMillis = 60_000)

        val response = action.GetDescriptionGenerationStatus(
            GetRecommendationGenerationStatusRequest(productToken = productToken.toString()),
        )

        assertThat(response.status).isEqualTo(GetRecommendationGenerationStatusResponse.Status.GENERATING)
    }

    @Test
    fun `returns APPLIED when product has applied recommendation`() {
        val outcome = descriptionRecommendationService.createForDescription(
            productToken = productToken,
            recommendedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                englishCanonicalDescription = "Better description",
            ),
            creationSource = ProductListingQualityRecommendationCreationSource.REAL_TIME,
        )
        val recommendationToken = (outcome as DescriptionRecommendationCreationOutcome.CREATED).recommendationToken
        descriptionRecommendationService.applyRecommendation(productToken, recommendationToken)

        val response = action.GetDescriptionGenerationStatus(
            GetRecommendationGenerationStatusRequest(productToken = productToken.toString()),
        )

        assertThat(response.status).isEqualTo(GetRecommendationGenerationStatusResponse.Status.APPLIED)
    }

    @Test
    fun `returns UNSPECIFIED_NOT_GENERATING when product has no recommendation`() {
        val response = action.GetDescriptionGenerationStatus(
            GetRecommendationGenerationStatusRequest(productToken = productToken.toString()),
        )

        assertThat(response.status).isEqualTo(GetRecommendationGenerationStatusResponse.Status.UNSPECIFIED_NOT_GENERATING)
    }
}
