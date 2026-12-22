package com.faire.catalogs.product_listing_quality.actions

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.uploadImage
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForDescription
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForHeroImage
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForTitle
import com.faire.catalogs.product_listing_quality.endpoint.GetAppliedRecommendationsForProductAction
import com.faire.catalogs.product_listing_quality.updateListingQualityRecommendation
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductRequest
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductResponse
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Source
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.DESCRIPTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.HERO_IMAGE_SUGGESTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Type.TITLE
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RECOMMENDED_DESCRIPTION = "RECOMMENDED_DESCRIPTION"
private const val REPLACED_DESCRIPTION = "REPLACED_DESCRIPTION"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class GetAppliedRecommendationsForProductActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandUser: BrandUserTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        brandToken = testScenario.brandToken
        productToken = testScenario.productToken
    }

    @Test
    fun `returns an empty list if there are no recommendations`() {
        val response = getAppliedRecommendationsForProduct()
        assertThat(response.recommendations).isEmpty()
    }

    @Test
    fun `returns an empty list if there are only NEW recommendations`() {
        createTitleRecommendation()
        createDescriptionRecommendation()

        val response = getAppliedRecommendationsForProduct()
        assertThat(response.recommendations).isEmpty()
    }

    @Test
    fun `returns only APPLIED recommendation`() {
        val titleRecommendationToken = createTitleRecommendation()
        applyRecommendation(titleRecommendationToken)
        createDescriptionRecommendation() // Not applied, thus not returned

        val response = getAppliedRecommendationsForProduct()
        assertThat(response.recommendations).hasSize(1)
        with(response.recommendations.single()) {
            assertThat(token).isEqualTo(titleRecommendationToken.id)
            assertThat(productView!!.token).isEqualTo(productToken.id)
            assertThat(type).isEqualTo(TITLE)
            assertThat(source).isEqualTo(Source.OFFLINE)
        }
    }

    @Test
    fun `hero-image recommendation payload and source are populated`() {
        val recommendedImageToken = brandUser.uploadImage().token!!.toToken<IMAGE>()
        val recToken = createHeroImageRecommendation(recommendedImageToken, creationSource = REAL_TIME)
        applyRecommendation(recToken)

        val response = getAppliedRecommendationsForProduct()
        assertThat(response.recommendations).hasSize(1)
        with(response.recommendations.single()) {
            assertThat(token).isEqualTo(recToken.id)
            assertThat(type).isEqualTo(HERO_IMAGE_SUGGESTION)
            assertThat(source).isEqualTo(Source.REAL_TIME)
            assertThat(heroImageRecommendation).isNotNull()
            assertThat(heroImageRecommendation!!.recommendedImage!!.token).isEqualTo(recommendedImageToken.id)
        }
    }

    @Test
    fun `returns multiple APPLIED recommendations`() {
        val titleRecToken = createTitleRecommendation()
        applyRecommendation(titleRecToken)
        val descRecToken = createDescriptionRecommendation()
        applyRecommendation(descRecToken)

        val response = getAppliedRecommendationsForProduct()
        assertThat(response.recommendations.map { it.token })
            .containsExactlyInAnyOrder(titleRecToken.id, descRecToken.id)
    }

    @Test
    fun `can filter by type`() {
        val titleRecToken = createTitleRecommendation()
        applyRecommendation(titleRecToken)
        val descRecToken = createDescriptionRecommendation()
        applyRecommendation(descRecToken)

        val response = getAppliedRecommendationsForProduct(type = DESCRIPTION)
        assertThat(response.recommendations.map { it.token }).containsExactly(descRecToken.id)
    }

    @Test
    fun `description recommendation payload includes replaced text`() {
        val descRecToken = createDescriptionRecommendation(
            replacedDescription = REPLACED_DESCRIPTION,
        )
        applyRecommendation(descRecToken)

        val response = getAppliedRecommendationsForProduct(type = DESCRIPTION)

        with(response.recommendations.single()) {
            assertThat(token).isEqualTo(descRecToken.id)
            assertThat(descriptionRecommendation!!.recommendedText)
                .isEqualTo(RECOMMENDED_DESCRIPTION)
            assertThat(descriptionRecommendation!!.replacedText)
                .isEqualTo(REPLACED_DESCRIPTION)
        }
    }

    @Test
    fun `can filter by source`() {
        val titleRecToken = createTitleRecommendation() // OFFLINE
        applyRecommendation(titleRecToken)
        val descRecToken = createDescriptionRecommendation(creationSource = REAL_TIME)
        applyRecommendation(descRecToken)

        val response = getAppliedRecommendationsForProduct(source = Source.REAL_TIME)
        assertThat(response.recommendations.map { it.token }).containsExactly(descRecToken.id)
    }

    @Test
    fun `RPC entry point delegates to HTTP and returns APPLIED recommendations`() {
        val titleRecToken = createTitleRecommendation()
        applyRecommendation(titleRecToken)
        createDescriptionRecommendation() // Not applied, thus not returned

        val response = brandUser.action<GetAppliedRecommendationsForProductAction>()
            .GetAppliedRecommendationsForProduct(
                GetAppliedRecommendationsForProductRequest(
                    brandToken = brandToken.id,
                    productToken = productToken.id,
                ),
            )
        assertThat(response.recommendations.map { it.token }).containsExactly(titleRecToken.id)
        assertThat(response.recommendations.single().type).isEqualTo(TITLE)
    }

    private fun getAppliedRecommendationsForProduct(
        source: Source? = null,
        type: ProductListingQualityRecommendation.Type? = null,
    ): GetAppliedRecommendationsForProductResponse {
        return brandUser.action<GetAppliedRecommendationsForProductAction>()
            .getAppliedRecommendationsForProduct(
                brandTokenString = brandToken.id,
                productTokenString = productToken.id,
                source = source,
                type = type,
            )
    }

    private fun createTitleRecommendation(): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        val token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>()
        serviceEventFixture.createListingQualityRecommendationForTitle(
            productToken = productToken,
            brandToken = brandToken,
            token = token,
            recommendedTitle = "RECOMMENDED_TITLE",
            modelVersion = ProductListingQualityRecommendation.TitleRecommendation.ModelVersion.V1,
        )
        return token
    }

    private fun createHeroImageRecommendation(
        recommendedImageToken: Token<IMAGE>,
        creationSource: ProductListingQualityRecommendationCreationSource = OFFLINE,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        val token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>()
        serviceEventFixture.createListingQualityRecommendationForHeroImage(
            productToken = productToken,
            brandToken = brandToken,
            token = token,
            recommendedImageToken = recommendedImageToken,
            modelVersion = HeroImageRecommendation.ModelVersion.V1,
            creationSource = creationSource,
        )
        // The fixture defaults the type to HERO_IMAGE_AUTO_CROP; flip it to HERO_IMAGE_SUGGESTION
        // to match what listing-quality clients render.
        serviceEventFixture.updateListingQualityRecommendation(token) { event ->
            event.copy(type = HERO_IMAGE_SUGGESTION, recommendationType = HERO_IMAGE_SUGGESTION)
        }
        return token
    }

    private fun createDescriptionRecommendation(
        creationSource: ProductListingQualityRecommendationCreationSource = OFFLINE,
        replacedDescription: String? = null,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        val token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>()
        serviceEventFixture.createListingQualityRecommendationForDescription(
            productToken = productToken,
            brandToken = brandToken,
            token = token,
            recommendedDescription = RECOMMENDED_DESCRIPTION,
        )
        if (creationSource != OFFLINE || replacedDescription != null) {
            serviceEventFixture.updateListingQualityRecommendation(token) { event ->
                event.copy(
                    descriptionRecommendation = event.descriptionRecommendation!!.copy(
                        replacedDescription = replacedDescription,
                    ),
                    recommendationCreationSource = creationSource,
                )
            }
        }
        return token
    }

    private fun applyRecommendation(token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>) {
        serviceEventFixture.updateListingQualityRecommendation(token) { event ->
            event.copy(state = APPLIED)
        }
    }
}
