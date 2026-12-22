package com.faire.catalogs.units_sold_sync

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.ProductVariation
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionUnitsSoldSyncDeleteJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    lateinit var brand: BrandEvent
    lateinit var productOptionToken: String

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()

        productOptionToken = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("size", "small")), "smallSKU1")
            .build(brand).token!!
    }

    @Test
    @RunJobs
    fun `delete removes existing row`() {
        createUnitsSoldRecord(productOptionToken, unitsSold7d = 5L, unitsSold30d = 42L)
        assertUnitsSoldInDb(unitsSold7d = 5L, unitsSold30d = 42L)

        publishUnitsSoldSyncDeleteJob(listOf(productOptionToken))

        assertUnitsSoldNotInDb()
    }

    @Test
    @RunJobs
    fun `delete is a no-op when row does not exist`() {
        publishUnitsSoldSyncDeleteJob(listOf(productOptionToken))

        assertUnitsSoldNotInDb()
    }

    private fun createUnitsSoldRecord(
        tokenString: String,
        unitsSold7d: Long,
        unitsSold30d: Long,
    ) {
        transactor.callPrimary { session ->
            val row = DbCatalogProductOptionUnitsSold(
                productOptionToken = tokenString.toToken(),
                unitsSold7d = unitsSold7d,
                unitsSold30d = unitsSold30d,
                unitsSold90d = 0L,
            )
            session.save(row)
        }
    }

    private fun publishUnitsSoldSyncDeleteJob(tokens: List<String>) {
        jobPublisher.publish(
            ProductOptionUnitsSoldSyncDeleteJob(
                productOptionTokens = tokens,
            ),
        )
    }

    private fun assertUnitsSoldNotInDb(productOptionToken: String = this.productOptionToken) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                ProductOptionUnitsSoldQueries.findByTokenOrNull(
                    session = session,
                    token = productOptionToken.toToken(),
                ),
            ).isNull()
        }
    }

    private fun assertUnitsSoldInDb(
        unitsSold7d: Long,
        unitsSold30d: Long,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val row = ProductOptionUnitsSoldQueries.findByTokenOrNull(
                session = session,
                token = productOptionToken.toToken(),
            )!!
            assertThat(row.unitsSold7d).isEqualTo(unitsSold7d)
            assertThat(row.unitsSold30d).isEqualTo(unitsSold30d)
        }
    }
}
