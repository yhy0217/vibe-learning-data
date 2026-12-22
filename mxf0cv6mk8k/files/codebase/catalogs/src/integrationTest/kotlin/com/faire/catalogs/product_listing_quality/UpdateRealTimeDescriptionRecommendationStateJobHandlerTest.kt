package com.faire.catalogs.product_listing_quality

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationCreationOutcome
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationGenerator
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_EDITED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.APPLY_RECOMMENDED
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.ApplicationRule.REVERT
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ORIGINAL_DESCRIPTION = "Short original"
private const val RECOMMENDED_DESCRIPTION = "This is a beautifully AI-generated product description that is much longer and more detailed"

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class UpdateRealTimeDescriptionRecommendationStateJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var descriptionRecommendationService: DescriptionRecommendationService

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brand = brand)
        product = productBuilderProvider.get()
            .setDescription(ORIGINAL_DESCRIPTION)
            .build(brand)
        productToken = product.token!!.toToken()

        jobPublisher.clearJobs<UpdateRealTimeDescriptionRecommendationStateJob>()
    }

    @Test
    @RunJobs
    fun `marks recommendation as REVERTED when description restored to original`() {
        val recommendationToken = createAppliedRecommendation()

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.APPLIED)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = null,
            expectedApplicationRule = APPLY_RECOMMENDED,
        )

        brandUserTester.updateProduct(
            product.copy(description = ORIGINAL_DESCRIPTION),
        )

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.REVERTED)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = null,
            expectedApplicationRule = REVERT,
        )
    }

    @Test
    @RunJobs
    fun `marks recommendation as OVERWRITTEN when description changed to something new`() {
        val recommendationToken = createAppliedRecommendation()
        val editedDescription = "Something completely different from both original and recommended"

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.APPLIED)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = null,
            expectedApplicationRule = APPLY_RECOMMENDED,
        )

        brandUserTester.updateProduct(
            product.copy(description = editedDescription),
        )

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.OVERWRITTEN)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = editedDescription,
            expectedApplicationRule = APPLY_EDITED,
        )
    }

    @Test
    @RunJobs
    fun `marks recommendation back to APPLIED when description matches recommended`() {
        val recommendationToken = createAppliedRecommendation()

        // First, change description to something else to get OVERWRITTEN
        brandUserTester.updateProduct(
            product.copy(description = "Temporary different description for testing"),
        )

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.OVERWRITTEN)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = "Temporary different description for testing",
            expectedApplicationRule = APPLY_EDITED,
        )

        // Now change back to the recommended description
        brandUserTester.updateProduct(
            product.copy(description = RECOMMENDED_DESCRIPTION),
        )

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.APPLIED)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = null,
            expectedApplicationRule = APPLY_RECOMMENDED,
        )
    }

    @Test
    @RunJobs
    fun `publishes recommendation event when overwritten description changes again`() {
        val recommendationToken = createAppliedRecommendation()
        val firstEditedDescription = "First custom description"
        val secondEditedDescription = "Second custom description"

        brandUserTester.updateProduct(
            product.copy(description = firstEditedDescription),
        )

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.OVERWRITTEN)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = firstEditedDescription,
            expectedApplicationRule = APPLY_EDITED,
        )

        eventBus.clearEvents<ProductListingQualityRecommendationEvent>()

        brandUserTester.updateProduct(
            product.copy(description = secondEditedDescription),
        )

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.OVERWRITTEN)
        assertDescriptionApplication(
            recommendationToken = recommendationToken,
            expectedOverrideDescription = secondEditedDescription,
            expectedApplicationRule = APPLY_EDITED,
        )

        val events = eventBus.takeEvents<ProductListingQualityRecommendationEvent>()
        assertThat(events).hasSize(1)
        assertThat(events.single().token).isEqualTo(recommendationToken)
        assertThat(events.single().state).isEqualTo(ProductListingQualityRecommendationState.OVERWRITTEN)
        with(events.single().descriptionRecommendation!!) {
            assertThat(overrideDescription).isEqualTo(secondEditedDescription)
            assertThat(applicationRule).isEqualTo(APPLY_EDITED)
        }
    }

    @Test
    @RunJobs
    fun `does not change state when description still matches recommended`() {
        val recommendationToken = createAppliedRecommendation()

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.APPLIED)

        // Update product name only, not description
        brandUserTester.updateProduct(
            product.copy(name = "Updated product name"),
        )

        assertRecommendationState(recommendationToken, ProductListingQualityRecommendationState.APPLIED)
    }

    private fun createAppliedRecommendation(): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        val outcome = descriptionRecommendationService.createForDescription(
            productToken = productToken,
            recommendedDescription = DescriptionRecommendationGenerator.LocalizedDescription(
                englishCanonicalDescription = RECOMMENDED_DESCRIPTION,
            ),
            creationSource = ProductListingQualityRecommendationCreationSource.REAL_TIME,
        )
        val recommendationToken = (outcome as DescriptionRecommendationCreationOutcome.CREATED).recommendationToken
        descriptionRecommendationService.applyRecommendation(productToken, recommendationToken)

        product = product.copy(description = RECOMMENDED_DESCRIPTION)
        jobPublisher.clearJobs<UpdateRealTimeDescriptionRecommendationStateJob>()

        return recommendationToken
    }

    private fun assertRecommendationState(
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
        expectedState: ProductListingQualityRecommendationState,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val recommendation = ProductListingQualityRecommendationQueries
                .findByToken(session, recommendationToken)
            assertThat(recommendation.state).isEqualTo(expectedState)
        }
    }

    private fun assertDescriptionApplication(
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
        expectedOverrideDescription: String?,
        expectedApplicationRule: ApplicationRule,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val recommendation = ProductListingQualityRecommendationQueries
                .findByToken(session, recommendationToken)
            with(recommendation.descriptionRecommendation!!) {
                assertThat(overrideDescription).isEqualTo(expectedOverrideDescription)
                assertThat(applicationRule).isEqualTo(expectedApplicationRule)
            }
        }
    }
}
