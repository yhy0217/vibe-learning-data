package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.service.ProductOptionInventorySignalsWriter
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductOptionInventorySignalsQueriesTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `findByTokenOrNull returns inventory_status and is_selling_fast`() {
        val optionToken: Token<PRODUCT_OPTION> = tokenGenerator.generateToken(PRODUCT_OPTION)

        transactor.callPrimary { session ->
            ProductOptionInventorySignalsWriter.upsert(
                session = session,
                productOptionToken = optionToken,
                inventoryStatus = ProductOptionInventoryStatus.LOW_STOCK,
                isSellingFast = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbSignals = ProductOptionInventorySignalsQueries.findByTokenOrNull(session, optionToken)
            assertThat(dbSignals).isNotNull()
            assertThat(dbSignals!!.inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
            assertThat(dbSignals.isSellingFast).isTrue()
        }
    }

    @Test
    fun `upsert updates existing row across separate transactions`() {
        val optionToken: Token<PRODUCT_OPTION> = tokenGenerator.generateToken(PRODUCT_OPTION)

        transactor.callPrimary { session ->
            ProductOptionInventorySignalsWriter.upsert(
                session,
                optionToken,
                ProductOptionInventoryStatus.IN_STOCK,
                isSellingFast = false,
            )
        }

        transactor.callPrimary { session ->
            ProductOptionInventorySignalsWriter.upsert(
                session,
                optionToken,
                ProductOptionInventoryStatus.OUT_OF_STOCK,
                isSellingFast = true,
            )
        }

        // Third call exercises the version=1→2 update path (regression test for StaleObjectStateException)
        transactor.callPrimary { session ->
            ProductOptionInventorySignalsWriter.upsert(
                session,
                optionToken,
                ProductOptionInventoryStatus.LOW_STOCK,
                isSellingFast = false,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbSignals = ProductOptionInventorySignalsQueries.findByTokenOrNull(session, optionToken)
            assertThat(dbSignals!!.inventoryStatus).isEqualTo(ProductOptionInventoryStatus.LOW_STOCK)
            assertThat(dbSignals.isSellingFast).isFalse()
        }
    }
}
