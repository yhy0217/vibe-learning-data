package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.inventory_signals.jobs.BrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.jobs.MaybeRunBrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.WINDOW_MINUTES
import com.faire.catalogs.products.inventory_signals.service.InventoryAlertTransitionRecorder
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object BrandInventoryAlertDigestSchedulerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class BrandInventoryAlertDigestSchedulerTest {

    @MiskTestModule
    private val module = BrandInventoryAlertDigestSchedulerTestModule

    @Inject
    private lateinit var dbInventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transitionRecorder: InventoryAlertTransitionRecorder

    @Inject
    private lateinit var catalogProductFetcher: CatalogProductFetcher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        jobPublisher.clearAllJobs()
        jobPublisher.clearDelayedJobQueue()
    }

    @Test
    fun `recording a transition schedules a debounced maybe-run digest job`() {
        val product = createProduct()
        val expectedPublishAt = clock.currentDateTime().plusMinutes(WINDOW_MINUTES.toInt())

        recordOutOfStock(product)

        val delayed = jobPublisher.getDelayedJobsByType<MaybeRunBrandInventoryAlertDigestJob>().single()
        assertThat(delayed.job).isEqualTo(MaybeRunBrandInventoryAlertDigestJob(brandToken = brand.token))
        assertThat(delayed.publishAt.millis).isEqualTo(expectedPublishAt.millis)
        assertThat(jobPublisher.publishedJobsCount(BrandInventoryAlertDigestJob::class.java)).isEqualTo(0)
    }

    private fun createProduct(): Token<PRODUCT> {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        transactor.callPrimary { session ->
            dbInventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.OUT_OF_STOCK,
            )
        }
        return productToken
    }

    private fun recordOutOfStock(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            transitionRecorder.maybeRecord(
                session = session,
                dbProduct = catalogProductFetcher.findMutableByToken(session, productToken),
                fromStatus = ProductInventoryStatus.IN_STOCK,
                toStatus = ProductInventoryStatus.OUT_OF_STOCK,
            )
        }
    }
}
