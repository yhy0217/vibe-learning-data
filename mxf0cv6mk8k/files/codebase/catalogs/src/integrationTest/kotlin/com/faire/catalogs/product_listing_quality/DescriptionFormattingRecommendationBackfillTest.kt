package com.faire.catalogs.product_listing_quality

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.backfill.DescriptionFormattingRecommendationBackfill
import com.faire.catalogs.product_listing_quality.service.CatalogsDescriptionFormattingRecommendationCreator
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.APPLIED
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.STALE
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ORIGINAL_DESCRIPTION = "Original product description"
private const val FORMATTED_DESCRIPTION = "Beautifully formatted product description"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionFormattingRecommendationBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var descriptionFormattingRecommendationCreator: CatalogsDescriptionFormattingRecommendationCreator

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
    }

    @Test
    fun `backfill applies the IS_EXPERIMENT recommendation and updates the product description`() {
        seedIsExperimentRecommendation()

        backfila.runBackfill<DescriptionFormattingRecommendationBackfill>(dryRun = false)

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

            assertThat(ProductQueries.findByToken(session, productToken).description)
                .isEqualTo(FORMATTED_DESCRIPTION)
        }
    }

    @Test
    fun `backfill can be run multiple times, applying newly eligible recommendations on each run`() {
        seedIsExperimentRecommendation()
        backfila.runBackfill<DescriptionFormattingRecommendationBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductQueries.findByToken(session, productToken).description)
                .isEqualTo(FORMATTED_DESCRIPTION)
        }

        val secondProductToken = buildProductWithOriginalDescription()
        seedIsExperimentRecommendation(forProductToken = secondProductToken)

        backfila.runBackfill<DescriptionFormattingRecommendationBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            val secondApplied = ProductListingQualityRecommendationQueries
                .findAppliedByProductToken(session, secondProductToken)
                .single()
            assertThat(secondApplied.state).isEqualTo(APPLIED)
            assertThat(ProductQueries.findByToken(session, secondProductToken).description)
                .isEqualTo(FORMATTED_DESCRIPTION)

            assertThat(ProductQueries.findByToken(session, productToken).description)
                .isEqualTo(FORMATTED_DESCRIPTION)
        }
    }

    @Test
    fun `dry run does not modify recommendations or the product description`() {
        val seededToken = seedIsExperimentRecommendation()

        backfila.runBackfill<DescriptionFormattingRecommendationBackfill>(dryRun = true)

        transactor.callPrimaryReadOnly { session ->
            val recommendation = ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken)!!
            assertThat(recommendation.token).isEqualTo(seededToken)

            assertThat(ProductQueries.findByToken(session, productToken).description)
                .isEqualTo(ORIGINAL_DESCRIPTION)
        }
    }

    @Test
    fun `backfill marks recommendations STALE without applying when the description has changed`() {
        val seededToken = seedIsExperimentRecommendation()
        brandUserTester.updateProduct(product.copy(description = "Different description"))

        backfila.runBackfill<DescriptionFormattingRecommendationBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductListingQualityRecommendationQueries.findAppliedByProductToken(session, productToken))
                .isEmpty()
            assertThat(
                ProductListingQualityRecommendationQueries
                    .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken),
            ).isNull()
            assertThat(ProductListingQualityRecommendationQueries.findByToken(session, seededToken).state)
                .isEqualTo(STALE)
            assertThat(ProductQueries.findByToken(session, productToken).description)
                .isEqualTo("Different description")
        }

        backfila.runBackfill<DescriptionFormattingRecommendationBackfill>(dryRun = false)

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductListingQualityRecommendationQueries.findByToken(session, seededToken).state)
                .isEqualTo(STALE)
            assertThat(ProductListingQualityRecommendationQueries.findAppliedByProductToken(session, productToken))
                .isEmpty()
        }
    }

    private fun seedIsExperimentRecommendation(
        forProductToken: Token<PRODUCT> = productToken,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        descriptionFormattingRecommendationCreator.createRecommendation(
            productToken = forProductToken,
            formattedDescription = FORMATTED_DESCRIPTION,
            originalDescription = ORIGINAL_DESCRIPTION,
            shouldApplyRecommendation = false,
        )

        return transactor.callPrimaryReadOnly { session ->
            ProductListingQualityRecommendationQueries
                .findExistingIsExperimentDescriptionFormattingRecommendation(session, forProductToken)!!
                .token
        }
    }

    private fun buildProductWithOriginalDescription(): Token<PRODUCT> =
        productBuilderProvider.get()
            .setDescription(ORIGINAL_DESCRIPTION)
            .build(brand)
            .token!!
            .toToken()
}
