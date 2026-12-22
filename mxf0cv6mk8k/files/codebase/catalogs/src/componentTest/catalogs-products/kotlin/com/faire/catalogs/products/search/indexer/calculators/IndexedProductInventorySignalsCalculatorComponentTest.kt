package com.faire.catalogs.products.search.indexer.calculators

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductInventorySignalsCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.InventorySignalsUpdateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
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

private object IndexedProductInventorySignalsCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductInventorySignalsCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductInventorySignalsCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventorySignalsCalculator: IndexedProductInventorySignalsCalculator

    @Inject
    private lateinit var inventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand: BrandEvent = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
    }

    @Test
    fun `calculated product reflects the signal row's values`() {
        upsertSignals(inventoryStatus = ProductInventoryStatus.LOW_STOCK, isSellingFast = true)

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(inventoryStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
            assertThat(isSellingFast).isTrue()
        }
    }

    @Test
    fun `calculated product has null inventoryStatus and false isSellingFast when there is no signal row`() {
        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(inventoryStatus).isNull()
            assertThat(isSellingFast).isFalse()
        }
    }

    @Test
    fun `calculated product is recomputed after the signal row updates`() {
        upsertSignals(inventoryStatus = ProductInventoryStatus.IN_STOCK, isSellingFast = false)
        with(calculate()) {
            assertThat(inventoryStatus).isEqualTo(ProductInventoryStatus.IN_STOCK)
            assertThat(isSellingFast).isFalse()
        }

        transactor.callPrimary { session ->
            ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)!!
                .updateInventorySignals(
                    inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                    isSellingFast = true,
                )
        }

        with(calculate()) {
            assertThat(inventoryStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
            assertThat(isSellingFast).isTrue()
        }
    }

    private fun upsertSignals(
        inventoryStatus: ProductInventoryStatus,
        isSellingFast: Boolean,
    ) {
        transactor.callPrimary { session ->
            inventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = inventoryStatus,
                isSellingFast = isSellingFast,
            )
        }
    }

    private fun calculate(): InventorySignalsUpdateProduct = transactor.callPrimaryReadOnly { session ->
        inventorySignalsCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
    }
}
