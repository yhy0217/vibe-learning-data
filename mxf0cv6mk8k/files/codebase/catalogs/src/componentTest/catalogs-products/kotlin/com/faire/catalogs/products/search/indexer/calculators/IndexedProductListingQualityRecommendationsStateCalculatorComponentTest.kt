package com.faire.catalogs.products.search.indexer.calculators

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForDescription
import com.faire.catalogs.product_listing_quality.createListingQualityRecommendationForTitle
import com.faire.catalogs.product_listing_quality.updateListingQualityRecommendation
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductListingQualityRecommendationsStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityRecommendationsUpdateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductListingQualityRecommendationsStateCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductListingQualityRecommendationsStateCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductListingQualityRecommendationsStateCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var listingQualityRecommendationsCalculator: IndexedProductListingQualityRecommendationsStateCalculator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `only applied recommendations are calculated`() {
        val titleRecommendationToken = createTitleRecommendation(productToken, brand.token)
        val descriptionRecommendationToken = createDescriptionRecommendation(productToken, brand.token)

        updateRecommendationState(titleRecommendationToken, ProductListingQualityRecommendationState.APPLIED)
        updateRecommendationState(descriptionRecommendationToken, ProductListingQualityRecommendationState.SKIPPED)

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityRecommendations).containsOnly(ProductListingQualityRecommendation.Type.TITLE)
        }

        updateRecommendationState(descriptionRecommendationToken, ProductListingQualityRecommendationState.APPLIED)

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityRecommendations).containsExactlyInAnyOrder(
                ProductListingQualityRecommendation.Type.TITLE,
                ProductListingQualityRecommendation.Type.DESCRIPTION,
            )
        }
    }

    @Test
    fun `previous recommendations are removed once the state is no longer APPLIED`() {
        val titleRecommendationToken = createTitleRecommendation(productToken, brand.token)
        updateRecommendationState(titleRecommendationToken, ProductListingQualityRecommendationState.APPLIED)

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityRecommendations).containsOnly(ProductListingQualityRecommendation.Type.TITLE)
        }

        updateRecommendationState(titleRecommendationToken, ProductListingQualityRecommendationState.SKIPPED)

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityRecommendations).isEmpty()
        }
    }

    private fun createTitleRecommendation(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        return serviceEventFixture.createListingQualityRecommendationForTitle(
            productToken = productToken,
            brandToken = brandToken,
            token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>(),
            recommendedTitle = "Recommended Title",
            modelVersion = ModelVersion.V1,
        ).token
    }

    private fun createDescriptionRecommendation(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
        return serviceEventFixture.createListingQualityRecommendationForDescription(
            productToken = productToken,
            brandToken = brandToken,
            token = Token.generate<PRODUCT_LISTING_QUALITY_RECOMMENDATION>(),
            recommendedDescription = "Recommended Description",
        ).token
    }

    private fun updateRecommendationState(
        recommendationToken: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION>,
        state: ProductListingQualityRecommendationState,
    ) {
        serviceEventFixture.updateListingQualityRecommendation(recommendationToken) { event ->
            event.copy(
                state = state,
            )
        }
    }

    private fun calculate(): ListingQualityRecommendationsUpdateProduct = transactor.callPrimaryReadOnly { session ->
        listingQualityRecommendationsCalculator.calculate(
            session,
            ProductQueries.findByToken(session, productToken),
        ) as ListingQualityRecommendationsUpdateProduct
    }
}
