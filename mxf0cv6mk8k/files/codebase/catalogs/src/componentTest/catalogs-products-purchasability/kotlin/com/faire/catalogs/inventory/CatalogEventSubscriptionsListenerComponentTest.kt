package com.faire.catalogs.inventory

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.CatalogEventSubscriptionsMetricsQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductVariation
import com.faire.retailers.createEventSubscription
import com.faire.retailers.updateEventSubscription
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object CatalogEventSubscriptionsListenerComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogEventSubscriptionsListenerComponentTest {
    @MiskTestModule
    private val module = CatalogEventSubscriptionsListenerComponentTestModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var productToken: Token<PRODUCT_OPTION>
    private lateinit var retailerUserToken: Token<USER>

    @BeforeEach
    fun setup() {
        val brand = brandBuilderProvider.get().build()
        val outOfStockProduct = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("size", "small")), "smallSKU1") {
                availableUnits = -1
            }
            .build(brand)
        productToken = outOfStockProduct.options.first().token!!.toToken()
        retailerUserToken = Token.generate()
    }

    @Test
    @RunJobs
    fun `creating request on product option with no requests inserts new counter record`() {
        createEventSubscription()
        assertJobCountsMatchesExpected(1)
        assertEventSubscriptionsMetricsCount(productToken, expectedCount = 1L)
    }

    @Test
    @RunJobs
    fun `creating request on product option with requests increases the count`() {
        for (i in 1..5) {
            createEventSubscription(
                retailerUserToken = Token.generate<USER>(),
            )
            assertJobCountsMatchesExpected(i)
            assertEventSubscriptionsMetricsCount(productToken, expectedCount = i.toLong())
        }
    }

    @Test
    @RunJobs
    fun `creating request on bad product option does not create count`() {
        val badPoToken = Token.generate<PRODUCT_OPTION>()
        createEventSubscription(productOptionToken = badPoToken)

        assertJobCountsMatchesExpected(1)
        assertNoCountRecordsCreatedForProductOption(badPoToken)
    }

    @Test
    @RunJobs
    fun `same retailer creating request should not increase count`() {
        repeat(3) {
            createEventSubscription(retailerUserToken = retailerUserToken)
        }
        assertJobCountsMatchesExpected(1)
        assertEventSubscriptionsMetricsCount(productToken, expectedCount = 1L)
    }

    @Test
    @RunJobs
    fun `count is updated when event subscriptions are completed`() {
        createEventSubscription()
        updateEventSubscription(completed = true)

        assertJobCountsMatchesExpected(2)
        assertEventSubscriptionsMetricsCount(productToken, expectedCount = 0L)
    }

    @Test
    @RunJobs
    fun `single retailer deletes the request reduces count accurately`() {
        val retailerCancellingSubscription = Token.generate<USER>()
        createEventSubscription(retailerUserToken = retailerCancellingSubscription)

        // simulate other retailers subscribing
        repeat(3) {
            createEventSubscription(
                retailerUserToken = Token.generate(),
            )
        }
        updateEventSubscription(deletedByUser = true, retailerUserToken = retailerCancellingSubscription)

        assertJobCountsMatchesExpected(5)
        assertEventSubscriptionsMetricsCount(productToken, expectedCount = 3L)
    }

    @Test
    @RunJobs
    fun `retailer deletes request that has been completed does not decrease count to negative`() {
        createEventSubscription()

        updateEventSubscription(completed = true)
        updateEventSubscription(deletedByUser = true)

        assertJobCountsMatchesExpected(3)
        assertEventSubscriptionsMetricsCount(productToken, expectedCount = 0L)
    }

    private fun updateEventSubscription(
        retailerUserToken: Token<USER> = this.retailerUserToken,
        poToken: Token<PRODUCT_OPTION> = this.productToken,
        completed: Boolean = false,
        deletedByUser: Boolean = false,
    ) {
        if (completed) {
            serviceEventFixture.updateEventSubscription(
                eventIdentifier = poToken,
                recipientIdentifier = retailerUserToken,
            ) { it.copy(completedAt = clock.currentDateTime()) }
        } else if (deletedByUser) {
            serviceEventFixture.updateEventSubscription(
                eventIdentifier = poToken,
                recipientIdentifier = retailerUserToken,
            ) { it.copy(deletedByRecipient = true) }
        }
    }

    private fun createEventSubscription(
        retailerUserToken: Token<USER> = this.retailerUserToken,
        productOptionToken: Token<PRODUCT_OPTION> = this.productToken,
    ) {
        serviceEventFixture.createEventSubscription(
            eventIdentifier = productOptionToken,
            recipientIdentifier = retailerUserToken,
        )
    }

    private fun assertJobCountsMatchesExpected(expectedCount: Int) {
        val jobCount = jobPublisher.publishedJobsCount<CalculateBackInStockCatalogEventSubscriptionsJob>()
        assertThat(jobCount).isEqualTo(expectedCount)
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
