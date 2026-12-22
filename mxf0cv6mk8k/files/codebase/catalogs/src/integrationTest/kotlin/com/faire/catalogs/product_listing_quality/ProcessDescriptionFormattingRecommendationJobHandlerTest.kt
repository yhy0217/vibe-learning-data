package com.faire.catalogs.product_listing_quality

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.STALE
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ORIGINAL_DESCRIPTION = "Original product description"
private const val FORMATTED_DESCRIPTION = "Beautifully formatted product description"

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ProcessDescriptionFormattingRecommendationJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var handler: ProcessDescriptionFormattingRecommendationJobHandler

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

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

        jobPublisher.clearJobs<ProcessDescriptionFormattingRecommendationJob>()
    }

    @Test
    @RunJobs
    fun `creates recommendation when description matches`() {
        jobPublisher.publish(
            ProcessDescriptionFormattingRecommendationJob(
                productToken = productToken.id,
                formattedDescription = FORMATTED_DESCRIPTION,
                originalDescription = ORIGINAL_DESCRIPTION,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val recommendation = ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken)!!

            val descriptionRecommendation = recommendation.descriptionRecommendation!!
            assertThat(descriptionRecommendation.recommendedDescription).isEqualTo(FORMATTED_DESCRIPTION)
            assertThat(descriptionRecommendation.replacedDescription).isEqualTo(ORIGINAL_DESCRIPTION)
            assertThat(descriptionRecommendation.localeKey).isEqualTo(LocaleKey.ENGLISH)

            assertThat(ProductQueries.findByToken(session, productToken).description)
                .isEqualTo(ORIGINAL_DESCRIPTION)
        }
    }

    @Test
    @RunJobs
    fun `applies recommendation and updates product description when shouldApplyRecommendation is true`() {
        jobPublisher.publish(
            ProcessDescriptionFormattingRecommendationJob(
                productToken = productToken.id,
                formattedDescription = FORMATTED_DESCRIPTION,
                originalDescription = ORIGINAL_DESCRIPTION,
                shouldApplyRecommendation = true,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val appliedRecommendation = ProductListingQualityRecommendationQueries
                .findAppliedByProductToken(session, productToken)
                .single()
            assertThat(appliedRecommendation.state).isEqualTo(APPLIED)
            assertThat(appliedRecommendation.descriptionRecommendation!!.recommendedDescription)
                .isEqualTo(FORMATTED_DESCRIPTION)

            assertThat(
                ProductListingQualityRecommendationQueries
                    .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken),
            ).isNull()

            val updatedProduct = ProductQueries.findByToken(session, productToken)

            assertThat(updatedProduct.description).isEqualTo(FORMATTED_DESCRIPTION)
            assertThat(updatedProduct.name).isEqualTo(product.name)
        }
    }

    @Test
    fun `skips when description has changed`() {
        brandUserTester.updateProduct(
            product.copy(description = "Different description"),
        )

        val result = handler.handle(
            ProcessDescriptionFormattingRecommendationJob(
                productToken = productToken.id,
                formattedDescription = FORMATTED_DESCRIPTION,
                originalDescription = ORIGINAL_DESCRIPTION,
            ),
        )

        assertThat(result.state).isEqualTo(RunState.SKIPPED)

        // Verify no recommendation was created
        transactor.callPrimaryReadOnly { session ->
            val recommendation = ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken)
            assertThat(recommendation).isNull()
        }
    }

    @Test
    fun `skips when the brand is excluded from description formatting`() {
        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brand.token,
            featureType = BrandFeatureExclusionType.DESCRIPTION_FORMATTING,
        )

        val result = handler.handle(
            ProcessDescriptionFormattingRecommendationJob(
                productToken = productToken.id,
                formattedDescription = FORMATTED_DESCRIPTION,
                originalDescription = ORIGINAL_DESCRIPTION,
                shouldApplyRecommendation = true,
            ),
        )

        assertThat(result.state).isEqualTo(RunState.SKIPPED)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductListingQualityRecommendationQueries
                    .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken),
            ).isNull()
            assertThat(ProductQueries.findByToken(session, productToken).description)
                .isEqualTo(ORIGINAL_DESCRIPTION)
        }
    }

    @Test
    @RunJobs
    fun `marks existing IS_EXPERIMENT recommendation as STALE when creating new one`() {
        jobPublisher.publish(
            ProcessDescriptionFormattingRecommendationJob(
                productToken = productToken.id,
                formattedDescription = FORMATTED_DESCRIPTION,
                originalDescription = ORIGINAL_DESCRIPTION,
            ),
        )

        // Get the first recommendation token
        val firstRecommendationToken = transactor.callPrimaryReadOnly { session ->
            ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken)!!
                .token
        }

        // Create second recommendation (should mark first as STALE)
        jobPublisher.publish(
            ProcessDescriptionFormattingRecommendationJob(
                productToken = productToken.id,
                formattedDescription = "Another formatted description",
                originalDescription = ORIGINAL_DESCRIPTION,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            // Verify first recommendation is now STALE
            val firstRecommendation = ProductListingQualityRecommendationQueries.findByToken(session, firstRecommendationToken)
            assertThat(firstRecommendation.state).isEqualTo(STALE)

            // Verify new IS_EXPERIMENT recommendation exists
            val newRecommendation = ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken)!!

            assertThat(newRecommendation.token).isNotEqualTo(firstRecommendationToken)
            assertThat(newRecommendation.descriptionRecommendation!!.recommendedDescription)
                .isEqualTo("Another formatted description")
        }
    }
}
