package com.faire.catalogs.inventory

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.backfill.CatalogEventSubscriptionsMetricsBackfill
import com.faire.catalogs.persistence.queries.CatalogEventSubscriptionsMetricsQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CatalogEventSubscriptionsMetricsBackfillTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var catalogEventSubscriptionTestScenario: CatalogEventSubscriptionTestScenario.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var shirtBrand: BrandEvent
    private lateinit var shirtProduct1: Product
    private lateinit var shirtProduct1SmallOptionToken: Token<PRODUCT_OPTION>
    private lateinit var shirtProduct1MediumOptionToken: Token<PRODUCT_OPTION>
    private lateinit var shirtProduct1LargeOptionToken: Token<PRODUCT_OPTION>
    private lateinit var shirtProduct1XLargeOptionToken: Token<PRODUCT_OPTION>

    private lateinit var shirtProduct2: Product
    private lateinit var shirtProduct2SmallOptionToken: Token<PRODUCT_OPTION>
    private lateinit var shirtProduct2MediumOptionToken: Token<PRODUCT_OPTION>

    private lateinit var bookBrand: BrandEvent
    private lateinit var bookProduct1: Product
    private lateinit var bookProduct1OptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setup() {
        val eventSubscriptionFactory = catalogEventSubscriptionTestScenario.createWithSubscriptions(
            product1SmallOptionCount = 10,
            product1MediumOptionCount = 4,
            product2SmallOptionCount = 5,
            bookProduct1OptionCount = 3,
        )

        shirtBrand = eventSubscriptionFactory.shirtProductData.brand
        shirtProduct1 = eventSubscriptionFactory.shirtProductData.product1
        shirtProduct1SmallOptionToken = eventSubscriptionFactory.shirtProductData.product1SmallOptionToken
        shirtProduct1MediumOptionToken = eventSubscriptionFactory.shirtProductData.product1MediumOptionToken
        shirtProduct1LargeOptionToken = eventSubscriptionFactory.shirtProductData.product1LargeOptionToken
        shirtProduct1XLargeOptionToken = eventSubscriptionFactory.shirtProductData.product1XLargeOptionToken

        shirtProduct2 = eventSubscriptionFactory.shirtProductData.product2
        shirtProduct2SmallOptionToken = eventSubscriptionFactory.shirtProductData.product2SmallOptionToken
        shirtProduct2MediumOptionToken = eventSubscriptionFactory.shirtProductData.product2MediumOptionToken

        bookBrand = eventSubscriptionFactory.bookProductData.brand
        bookProduct1 = eventSubscriptionFactory.bookProductData.product1
        bookProduct1OptionToken = eventSubscriptionFactory.bookProductData.product1OptionToken
    }

    @Test
    @RunJobs
    fun `Backfill with no param runs on all product options`() {
        backfila.runBackfill<CatalogEventSubscriptionsMetricsBackfill, CatalogEventSubscriptionsMetricsBackfill.Params>(
            dryRun = false,
            params = CatalogEventSubscriptionsMetricsBackfill.Params(
                productOptionTokens = "",
                brandTokens = "",
            ),
        )

        assertEventSubscriptionsMetricsCount(shirtProduct1SmallOptionToken, expectedCount = 10)
        assertEventSubscriptionsMetricsCount(shirtProduct1MediumOptionToken, expectedCount = 4)
        assertEventSubscriptionsMetricsCount(shirtProduct2SmallOptionToken, expectedCount = 5)
        assertEventSubscriptionsMetricsCount(bookProduct1OptionToken, expectedCount = 3)

        // options w/ no subscriptions skipped
        assertNoCountRecordsCreatedForProductOption(shirtProduct1XLargeOptionToken)
        assertNoCountRecordsCreatedForProductOption(shirtProduct2MediumOptionToken)

        // In-stock options skipped
        assertNoCountRecordsCreatedForProductOption(shirtProduct1LargeOptionToken)
    }

    private fun assertEventSubscriptionsMetricsCount(
        productOptionToken: Token<PRODUCT_OPTION>,
        expectedCount: Long,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogEventSubscriptionsMetrics =
                CatalogEventSubscriptionsMetricsQueries.getMetricsByProductOptionToken(
                    productOptionToken = productOptionToken,
                    session = session,
                )
            assertThat(dbCatalogEventSubscriptionsMetrics).isNotNull()
            assertThat(dbCatalogEventSubscriptionsMetrics?.backInStockSubscriptionsCount).isEqualTo(expectedCount)
        }
    }

    private fun assertNoCountRecordsCreatedForProductOption(productOptionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogEventSubscriptionsMetrics =
                CatalogEventSubscriptionsMetricsQueries.getMetricsByProductOptionToken(
                    productOptionToken = productOptionToken,
                    session = session,
                )
            assertThat(dbCatalogEventSubscriptionsMetrics).isNull()
        }
    }
}
