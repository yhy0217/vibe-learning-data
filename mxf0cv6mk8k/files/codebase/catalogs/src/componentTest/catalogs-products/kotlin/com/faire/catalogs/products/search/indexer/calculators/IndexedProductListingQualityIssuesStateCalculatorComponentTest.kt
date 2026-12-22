package com.faire.catalogs.products.search.indexer.calculators

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.createProductListingQualityMetrics
import com.faire.catalogs.product_listing_quality.updateProductListingQualityMetrics
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductListingQualityIssuesStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.ListingQualityIssuesUpdateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.proto.data.ProductListingQualityIssueType.LOW_DESCRIPTION_QUALITY
import com.faire.proto.data.ProductListingQualityIssueType.LOW_IMAGE_RESOLUTION
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductListingQualityIssuesStateCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductListingQualityIssuesStateCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductListingQualityIssuesStateCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var listingQualityIssuesCalculator: IndexedProductListingQualityIssuesStateCalculator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand: BrandEvent = brandBuilderProvider.get().build()
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `listing quality issues are populated correctly`() {
        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityIssues).isEmpty()
        }

        serviceEventFixture.createProductListingQualityMetrics(
            productToken = productToken,
            issues = listOf(
                ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true),
                ListingQualityIssue(type = LOW_DESCRIPTION_QUALITY, active = true),
            ),
        )

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityIssues).containsExactlyInAnyOrder(
                LOW_IMAGE_RESOLUTION,
                LOW_DESCRIPTION_QUALITY,
            )
        }
    }

    @Test
    fun `only active listing quality issues are synced`() {
        serviceEventFixture.createProductListingQualityMetrics(
            productToken = productToken,
            issues = listOf(
                ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true),
                ListingQualityIssue(type = LOW_DESCRIPTION_QUALITY, active = true),
            ),
        )

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityIssues).containsExactlyInAnyOrder(
                LOW_IMAGE_RESOLUTION,
                LOW_DESCRIPTION_QUALITY,
            )
        }

        serviceEventFixture.updateProductListingQualityMetrics(productToken) { event ->
            event.copy(
                version = 2,
                issues = listOf(
                    ListingQualityIssue(type = LOW_IMAGE_RESOLUTION, active = true),
                    ListingQualityIssue(type = LOW_DESCRIPTION_QUALITY, active = false),
                ),
            )
        }

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(listingQualityIssues).containsExactly(LOW_IMAGE_RESOLUTION)
        }
    }

    private fun calculate(): ListingQualityIssuesUpdateProduct = transactor.callPrimaryReadOnly { session ->
        listingQualityIssuesCalculator.calculate(
            session,
            ProductQueries.findByToken(session, productToken),
        ) as ListingQualityIssuesUpdateProduct
    }
}
