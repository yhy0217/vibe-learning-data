package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.search.indexer.calculators.service.DormantStatusUpdateProduct
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductDormantStatusCalculator
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object IndexedProductDormantStatusCalculatorComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductDormantStatusCalculatorComponentTest {
    @MiskTestModule
    private val module = IndexedProductDormantStatusCalculatorComponentTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var dormantStatusCalculator: IndexedProductDormantStatusCalculator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var importedEntityWriteEnforcer: ImportedEntityWriteEnforcer

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var productToken: Token<PRODUCT>

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        productToken = productBuilderProvider.get().build(brand).token!!.toToken()
    }

    @Test
    fun `isDormant is true when the row is dormant eligible`() {
        saveDormantStatus(isDormantEligible = true)

        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(isDormant).isTrue()
        }
    }

    @Test
    fun `isDormant is false when the row is not dormant eligible`() {
        saveDormantStatus(isDormantEligible = false)

        assertThat(calculate().isDormant).isFalse()
    }

    @Test
    fun `isDormant is false when no row exists`() {
        with(calculate()) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(isDormant).isFalse()
        }
    }

    private fun calculate(): DormantStatusUpdateProduct = transactor.callPrimaryReadOnly { session ->
        dormantStatusCalculator.calculate(session, ProductQueries.findByToken(session, productToken))
    }

    private fun saveDormantStatus(isDormantEligible: Boolean) {
        importedEntityWriteEnforcer.allowImportedEntityWrites {
            transactor.callPrimary { session ->
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = productToken,
                        isDormantEligible = isDormantEligible,
                        computedAt = DateTime(clock.currentTimeMillis()),
                    ),
                )
            }
        }
    }
}
