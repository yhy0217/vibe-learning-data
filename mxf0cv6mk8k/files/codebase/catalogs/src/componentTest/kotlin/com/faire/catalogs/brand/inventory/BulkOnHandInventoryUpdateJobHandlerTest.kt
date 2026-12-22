package com.faire.catalogs.brand.inventory

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.BulkOnHandInventoryUpdateJobHandler
import com.faire.catalogs.inventory.jobs.BulkOnHandInventoryUpdateJob
import com.faire.catalogs.inventory.jobs.BulkOnHandInventoryUpdateJob.OptionOnHandUpdate
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.getOptionInventories
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.products.inventory.InventoryQuantity
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object BulkOnHandInventoryUpdateJobHandlerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class BulkOnHandInventoryUpdateJobHandlerTest {
    @MiskTestModule
    private val module = BulkOnHandInventoryUpdateJobHandlerTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var handler: BulkOnHandInventoryUpdateJobHandler

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `applies the on hand units carried by the job`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val optionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        val jobRun = handler.handle(job(brand.token, optionToken, onHandUnits = 20L))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(brandUser.getOptionInventories().options.single().onHandQuantity!!.quantity).isEqualTo(20)
    }

    @Test
    fun `running the same job again leaves the inventory unchanged`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val optionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()
        val sameJob = job(brand.token, optionToken, onHandUnits = 20L)

        handler.handle(sameJob)
        handler.handle(sameJob)

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(availableQuantity!!.quantity).isEqualTo(20)
        }
    }

    private fun job(
        brandToken: Token<BRAND>,
        optionToken: Token<PRODUCT_OPTION>,
        onHandUnits: Long?,
    ): BulkOnHandInventoryUpdateJob {
        return BulkOnHandInventoryUpdateJob(
            brandToken = brandToken,
            onHandUpdates = listOf(
                OptionOnHandUpdate(
                    optionToken = optionToken,
                    onHandQuantity = InventoryQuantity.fromNullableLong(onHandUnits),
                ),
            ),
            changeSource = null,
        )
    }
}
