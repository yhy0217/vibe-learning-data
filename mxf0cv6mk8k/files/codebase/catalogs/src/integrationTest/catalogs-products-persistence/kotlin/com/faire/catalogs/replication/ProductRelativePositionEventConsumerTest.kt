package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.arrangement.entities.DbCatalogProductRelativePositionTable
import com.faire.catalogs.persistence.arrangement.queries.ProductRelativePositionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.createProductRelativePosition
import com.faire.products.updateProductRelativePosition
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val INITIAL_POSITION = 7L
private const val REORDERED_POSITION = 2L

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOM_ARRANGEMENT)
internal class ProductRelativePositionEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `a product's arrangement position is replicated into catalogs`() {
        serviceEventFixture.createProductRelativePosition(
            productToken = productToken,
            brandToken = brandToken,
            makerRelativePosition = INITIAL_POSITION,
        )

        assertThat(replicatedPosition()).isEqualTo(ReplicatedPosition(brandToken, INITIAL_POSITION))
    }

    @Test
    fun `a reordered product syncs its new position onto the same row`() {
        serviceEventFixture.createProductRelativePosition(
            productToken = productToken,
            brandToken = brandToken,
            makerRelativePosition = INITIAL_POSITION,
        )
        serviceEventFixture.updateProductRelativePosition(productToken) { event ->
            event.copy(makerRelativePosition = REORDERED_POSITION)
        }

        assertThat(replicatedPosition()).isEqualTo(ReplicatedPosition(brandToken, REORDERED_POSITION))
        assertThat(replicatedRowCount()).isEqualTo(1)
    }

    @Test
    fun `a product with no arrangement position has no replicated row`() {
        assertThat(replicatedPosition()).isNull()
    }

    private fun replicatedPosition(): ReplicatedPosition? {
        return transactor.callPrimaryReadOnly { session ->
            ProductRelativePositionQueries.findByProductTokens(session, listOf(productToken))
                .singleOrNull()
                ?.let { ReplicatedPosition(it.brandToken, it.makerRelativePosition) }
        }
    }

    private fun replicatedRowCount(): Int {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductRelativePositionTable) { relativePositions ->
                addEq(relativePositions.productToken, productToken)
            }.list().size
        }
    }

    private data class ReplicatedPosition(val brandToken: Token<BRAND>, val makerRelativePosition: Long)
}
