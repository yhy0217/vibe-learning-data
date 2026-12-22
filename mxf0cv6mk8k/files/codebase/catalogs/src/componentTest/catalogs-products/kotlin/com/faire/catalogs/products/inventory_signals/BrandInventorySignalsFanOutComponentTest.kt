package com.faire.catalogs.products.inventory_signals

import com.faire.brand.updateBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsJob
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsPageJob
import com.faire.catalogs.products.sync.jobs.RecomputeOptionInventorySignalsJob
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.units_sold_sync.ProductOptionUnitsSoldSyncUpsertJob
import com.faire.catalogs.units_sold_sync.UnitsSoldRecord
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object BrandInventorySignalsFanOutComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class BrandInventorySignalsFanOutComponentTest {

    @MiskTestModule
    private val module = BrandInventorySignalsFanOutComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_PRODUCT_RECOMPUTE_DELAY_SECONDS, 0)

        brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().setAvailableUnits(10L).build(brand)
        productToken = product.token!!.toToken()
        productOptionToken = product.options.single().token!!.toToken()
        seedUnitsSold(unitsSold7d = 7L, unitsSold30d = 30L, unitsSold90d = 30L)

        jobPublisher.clearAllJobs()
    }

    @Test
    @RunJobs
    fun `brand lowStockLeadTimeDays change recomputes option and product signals`() {
        jobPublisher.publish(RecomputeOptionInventorySignalsJob(productOptionToken = productOptionToken))
        assertThat(loadOptionStatus()).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        jobPublisher.clearAllJobs()

        serviceEventFixture.updateBrand(brand.token) { it.copy(lowStockLeadTimeDays = 7) }

        assertThat(jobPublisher.publishedJobsCount(RecomputeBrandInventorySignalsJob::class.java)).isEqualTo(1)
        assertThat(loadOptionStatus()).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
        assertThat(loadProductStatus()).isEqualTo(ProductInventoryStatus.IN_STOCK)
    }

    @Test
    @RunJobs
    fun `clearing brand lowStockLeadTimeDays uses global threshold for option and product rollup`() {
        serviceEventFixture.updateBrand(brand.token) { it.copy(lowStockLeadTimeDays = 7) }
        assertThat(loadOptionStatus()).isEqualTo(ProductOptionInventoryStatus.IN_STOCK)
        assertThat(loadProductStatus()).isEqualTo(ProductInventoryStatus.IN_STOCK)
        jobPublisher.clearAllJobs()

        serviceEventFixture.updateBrand(brand.token) { it.copy(lowStockLeadTimeDays = null) }

        assertThat(jobPublisher.publishedJobsCount(RecomputeBrandInventorySignalsJob::class.java)).isEqualTo(1)
        assertThat(loadOptionStatus()).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        assertThat(loadProductStatus()).isEqualTo(ProductInventoryStatus.LOW_STOCK)
    }

    @Test
    @RunJobs
    fun `RecomputeBrandInventorySignalsJob persists low stock option signal and rolls up product`() {
        jobPublisher.clearAllJobs()

        jobPublisher.publish(RecomputeBrandInventorySignalsJob(brandToken = brand.token))

        assertThat(loadOptionStatus()).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
        assertThat(loadProductStatus()).isEqualTo(ProductInventoryStatus.LOW_STOCK)
    }

    @Test
    fun `brand job handler enqueues one page job per live option batch`() {
        jobPublisher.runJobs(shouldRunJobs = false)

        jobPublisher.publish(RecomputeBrandInventorySignalsJob(brandToken = brand.token))
        jobPublisher.processJobsOfType(RecomputeBrandInventorySignalsJob::class.java)

        val pageJobs = jobPublisher.takePublishedJobs<RecomputeBrandInventorySignalsPageJob>()
        assertThat(pageJobs).singleElement().satisfies({ pageJob ->
            assertThat(pageJob.brandToken).isEqualTo(brand.token)
            assertThat(pageJob.productOptionTokens).containsExactly(productOptionToken)
        })
        // Page jobs haven't run yet, so no Maybe-job (the page handler's downstream publish) exists.
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>()).isEmpty()
    }

    @Test
    fun `page job handler enqueues product rollup as one Maybe job after option recompute`() {
        jobPublisher.runJobs(shouldRunJobs = false)

        jobPublisher.publish(RecomputeBrandInventorySignalsJob(brandToken = brand.token))
        jobPublisher.processJobsOfType(RecomputeBrandInventorySignalsJob::class.java)
        jobPublisher.processJobsOfType(RecomputeBrandInventorySignalsPageJob::class.java)

        // The page handler emits one Maybe-job carrying the distinct product tokens it touched.
        // The downstream RecomputeProductInventorySignalsJob fan-out lives in the Maybe handler
        // (covered by MaybeRecomputeProductInventorySignalsJobHandlerTest).
        assertThat(jobPublisher.takePublishedJobs<MaybeRecomputeProductInventorySignalsJob>())
            .singleElement().extracting { it.productTokens }
            .isEqualTo(setOf(productToken))
    }

    @Test
    fun `brand job handler splits options across pages when page size is small`() {
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE, 2)
        val brandWithFiveOptions = brandBuilderProvider.get().build()
        val expectedOptionTokens = (1..5).map {
            productBuilderProvider.get().setAvailableUnits(10L).build(brandWithFiveOptions)
                .options.single().token!!.toToken<PRODUCT_OPTION>()
        }
        jobPublisher.clearAllJobs()
        jobPublisher.runJobs(shouldRunJobs = false)

        jobPublisher.publish(RecomputeBrandInventorySignalsJob(brandToken = brandWithFiveOptions.token))
        jobPublisher.processJobsOfType(RecomputeBrandInventorySignalsJob::class.java)

        val pageJobs = jobPublisher.takePublishedJobs<RecomputeBrandInventorySignalsPageJob>()
        assertThat(pageJobs).hasSize(3)
        assertThat(pageJobs.flatMap { it.productOptionTokens })
            .containsExactlyInAnyOrderElementsOf(expectedOptionTokens)
    }

    @Test
    fun `brand job handler uses minimum page size when configured page size is zero`() {
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_BRAND_FAN_OUT_PAGE_SIZE, 0)
        jobPublisher.runJobs(shouldRunJobs = false)

        jobPublisher.publish(RecomputeBrandInventorySignalsJob(brandToken = brand.token))
        jobPublisher.processJobsOfType(RecomputeBrandInventorySignalsJob::class.java)

        assertThat(jobPublisher.takePublishedJobs<RecomputeBrandInventorySignalsPageJob>())
            .singleElement().extracting { it.productOptionTokens }
            .isEqualTo(listOf(productOptionToken))
    }

    @Test
    fun `brand job handler omits soft-deleted options from page payloads`() {
        productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.SOFT_DELETED)
            .setAvailableUnits(10L)
            .build(brand)
        jobPublisher.clearAllJobs()
        jobPublisher.runJobs(shouldRunJobs = false)

        jobPublisher.publish(RecomputeBrandInventorySignalsJob(brandToken = brand.token))
        jobPublisher.processJobsOfType(RecomputeBrandInventorySignalsJob::class.java)

        val pageJobs = jobPublisher.takePublishedJobs<RecomputeBrandInventorySignalsPageJob>()
        assertThat(pageJobs).singleElement().extracting { it.productOptionTokens }
            .isEqualTo(listOf(productOptionToken))
    }

    private fun seedUnitsSold(
        unitsSold7d: Long,
        unitsSold30d: Long,
        unitsSold90d: Long,
    ) {
        jobPublisher.publish(
            ProductOptionUnitsSoldSyncUpsertJob(
                unitsSoldRecords = listOf(
                    UnitsSoldRecord(
                        productOptionToken = productOptionToken.id,
                        unitsSold7d = unitsSold7d,
                        unitsSold30d = unitsSold30d,
                        unitsSold90d = unitsSold90d,
                    ),
                ),
            ),
        )
    }

    private fun loadOptionStatus(): ProductOptionInventoryStatus? = transactor.callPrimaryReadOnly { session ->
        ProductOptionInventorySignalsQueries.findByTokenOrNull(session, productOptionToken)?.inventoryStatus
    }

    private fun loadProductStatus(): ProductInventoryStatus? = transactor.callPrimaryReadOnly { session ->
        ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)?.inventoryStatus
    }
}
