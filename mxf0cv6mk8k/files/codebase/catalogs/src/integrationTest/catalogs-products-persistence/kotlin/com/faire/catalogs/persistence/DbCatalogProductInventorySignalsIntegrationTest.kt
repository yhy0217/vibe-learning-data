package com.faire.catalogs.persistence

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import javax.persistence.PersistenceException

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class DbCatalogProductInventorySignalsIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var factory: DbCatalogProductInventorySignals.Factory

    @Test
    fun `findByToken returns inventory_status and is_selling_fast`() {
        val productToken = Token.generate<PRODUCT>()

        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                isSellingFast = true,
            )
        }

        transactor.callPrimary { session ->
            val loaded = ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)!!
            assertThat(loaded.inventoryStatus).isEqualTo(ProductInventoryStatus.LOW_STOCK)
            assertThat(loaded.isSellingFast).isTrue()
        }
    }

    @Test
    fun `duplicate product_token violates unique constraint`() {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            factory.create(session = session, productToken = productToken)
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                factory.create(session = session, productToken = productToken)
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }
}
