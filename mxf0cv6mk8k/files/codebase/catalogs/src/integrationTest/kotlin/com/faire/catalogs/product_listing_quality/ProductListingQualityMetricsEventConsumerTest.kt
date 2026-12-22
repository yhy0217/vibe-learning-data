package com.faire.catalogs.product_listing_quality

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityMetricsQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent.ListingQualityIssue
import com.faire.proto.data.Product
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.data.ProductListingQualityIssueType.LOW_DESCRIPTION_QUALITY
import com.faire.proto.data.ProductListingQualityIssueType.LOW_TITLE_QUALITY
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductListingQualityMetricsEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
    }

    @Test
    fun `consumption works as expected`() {
        // Can create
        serviceEventFixture.createProductListingQualityMetrics(productToken, issues = listOf())

        transactor.callPrimaryReadOnly { session ->
            with(ProductListingQualityMetricsQueries.getOrNullByProductToken(session, productToken)!!) {
                assertThat(lastCalculatedProductVersion).isNull()
                assertThat(allIssues).isEmpty()
            }
        }

        // Can update
        serviceEventFixture.updateProductListingQualityMetrics(productToken) { event ->
            event.copy(
                version = 2,
                lastCalculatedProductVersion = 2,
                issues = listOf(
                    ListingQualityIssue(type = LOW_TITLE_QUALITY, active = true),
                    ListingQualityIssue(type = LOW_DESCRIPTION_QUALITY, active = false),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            with(ProductListingQualityMetricsQueries.getOrNullByProductToken(session, productToken)!!) {
                assertThat(lastCalculatedProductVersion).isEqualTo(2)
                assertThat(allIssues)
                    .extracting<Pair<ProductListingQualityIssueType, Boolean>> { issue ->
                        Pair(issue.productListingQualityIssueType, issue.active)
                    }.containsExactlyInAnyOrder(
                        Pair(LOW_TITLE_QUALITY, true),
                        Pair(LOW_DESCRIPTION_QUALITY, false),
                    )
            }
        }
    }
}
