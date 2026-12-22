package com.faire.catalogs.products.inventory_signals

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.inventory_signals.service.ProductInventorySignalRecomputer
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object ProductInventorySignalRecomputerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

/** Component tests for [ProductInventorySignalRecomputer]'s rollup-and-upsert behavior. */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class ProductInventorySignalRecomputerTest {

    @MiskTestModule
    private val module = ProductInventorySignalRecomputerTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var computationService: InventorySignalComputationService

    @Inject
    private lateinit var catalogProductFetcher: CatalogProductFetcher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionTokenA: Token<PRODUCT_OPTION>
    private lateinit var optionTokenB: Token<PRODUCT_OPTION>
    private lateinit var optionTokenC: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()

        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "Small")
            .addProductOptionVariant("Size", "Medium")
            .addProductOptionVariant("Size", "Large")
            .build(brand)

        productToken = product.token!!.toToken()
        optionTokenA = product.options[0].token!!.toToken()
        optionTokenB = product.options[1].token!!.toToken()
        optionTokenC = product.options[2].token!!.toToken()
    }

    @Test
    fun `recomputeAndUpsert rolls up mixed option statuses to product signal row`() {
        // Pre-seed option signal rows with deterministic statuses:
        //   Option A: LOW_STOCK
        //   Option B: OUT_OF_STOCK
        //   Option C: OUT_OF_STOCK
        // Per recomputeInventoryStatusForProduct precedence: IN_STOCK wins if any; otherwise
        // LOW_STOCK wins if any. With no IN_STOCK option, rollup → LOW_STOCK.
        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionInventorySignals(
                    productOptionToken = optionTokenA,
                    inventoryStatus = ProductOptionInventoryStatus.LOW_STOCK,
                    isSellingFast = false,
                ),
            )
            session.save(
                DbCatalogProductOptionInventorySignals(
                    productOptionToken = optionTokenB,
                    inventoryStatus = ProductOptionInventoryStatus.OUT_OF_STOCK,
                    isSellingFast = false,
                ),
            )
            session.save(
                DbCatalogProductOptionInventorySignals(
                    productOptionToken = optionTokenC,
                    inventoryStatus = ProductOptionInventoryStatus.OUT_OF_STOCK,
                    isSellingFast = false,
                ),
            )
        }

        transactor.callPrimary { session ->
            val dbProduct = catalogProductFetcher.findMutableByToken(session, productToken)
            ProductInventorySignalRecomputer.recomputeAndUpsert(
                session = session,
                dbProduct = dbProduct,
                computationService = computationService,
            )
        }

        val productRow = transactor.callPrimaryReadOnly { session ->
            ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)
        }!!
        with(productRow) {
            assertThat(inventoryStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
            assertThat(isSellingFast).isFalse()
        }
    }
}
