package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.persistence.DbProductLeadTimeTable
import com.faire.carts.persistence.ProductLeadTimeQueries
import com.faire.catalogs.products.createProductLeadTime
import com.faire.catalogs.products.updateProductLeadTime
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    @RunJobs
    fun `replicates product lead time events`() {
        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 1L,
            expectedVersion = 0L,
            expectedLowerBound = 3L,
            expectedUpperBound = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(
                lowerBoundLeadTimeDays = 5L,
                upperBoundLeadTimeDays = null,
            )
        }

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 2L,
            expectedVersion = 1L,
            expectedLowerBound = 5L,
            expectedUpperBound = null,
        )
    }

    @Test
    @RunJobs
    fun `deleted=true event marks replica deleted and preserves bounds`() {
        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(
                deleted = true,
                lowerBoundLeadTimeDays = 3L,
                upperBoundLeadTimeDays = 7L,
            )
        }

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 2L,
            expectedVersion = 1L,
            expectedDeleted = true,
            expectedLowerBound = 3L,
            expectedUpperBound = 7L,
        )
    }

    @Test
    @RunJobs
    fun `deleted=false event restores bounds in replica`() {
        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(deleted = true, lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L)
        }

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(deleted = false, lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 10L)
        }

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 3L,
            expectedVersion = 2L,
            expectedDeleted = false,
            expectedLowerBound = 5L,
            expectedUpperBound = 10L,
        )
    }

    @Test
    @RunJobs
    fun `deleted rows are excluded from read-path query`() {
        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(deleted = true, lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L)
        }

        transactor.callReplicaReadOnly { session ->
            val result = ProductLeadTimeQueries.findByProductTokens(session, listOf(productToken))
            assertThat(result).isEmpty()
        }
    }

    private fun assertLeadTime(
        productToken: Token<PRODUCT>,
        expectedSourceVersion: Long,
        expectedVersion: Long,
        expectedDeleted: Boolean = false,
        expectedLowerBound: Long?,
        expectedUpperBound: Long?,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbLeadTime = session.createYawnCriteria(DbProductLeadTimeTable) { leadTime ->
                addEq(leadTime.productToken, productToken)
            }.uniqueResult()

            assertThat(dbLeadTime).isNotNull()
            with(dbLeadTime!!) {
                assertThat(sourceVersion).isEqualTo(expectedSourceVersion)
                assertThat(version).isEqualTo(expectedVersion)
                assertThat(deleted).isEqualTo(expectedDeleted)
                assertThat(lowerBoundLeadTimeDays).isEqualTo(expectedLowerBound)
                assertThat(upperBoundLeadTimeDays).isEqualTo(expectedUpperBound)
            }
        }
    }
}
