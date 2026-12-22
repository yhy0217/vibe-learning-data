package com.faire.layout.replication

import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.catalogs.products.createProductLeadTime
import com.faire.catalogs.products.updateProductLeadTime
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductLeadTimeTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var consumer: ProductLeadTimeEventConsumer

    @Test
    fun `replicates product lead time events`() {
        val productToken = createProduct()

        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 1L,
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
            expectedLowerBound = 5L,
            expectedUpperBound = null,
        )
    }

    @Test
    fun `deleted event marks the replica deleted and preserves bounds`() {
        val productToken = createProduct()

        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(deleted = true)
        }

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 2L,
            expectedDeleted = true,
            expectedLowerBound = 3L,
            expectedUpperBound = 7L,
        )
    }

    @Test
    fun `undeleted event restores bounds in the replica`() {
        val productToken = createProduct()

        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(deleted = true)
        }

        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(
                deleted = false,
                lowerBoundLeadTimeDays = 5L,
                upperBoundLeadTimeDays = 10L,
            )
        }

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 3L,
            expectedLowerBound = 5L,
            expectedUpperBound = 10L,
        )
    }

    @Test
    fun `consuming a batch syncs every product in the batch`() {
        val productTokenA = createProduct()
        val productTokenB = createProduct()

        consumer.consumeBatch(
            listOf(
                leadTimeEvent(productTokenA, lowerBoundLeadTimeDays = 1L, upperBoundLeadTimeDays = 2L),
                leadTimeEvent(productTokenB, lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 4L),
            ),
        )

        assertLeadTime(
            productToken = productTokenA,
            expectedSourceVersion = 1L,
            expectedLowerBound = 1L,
            expectedUpperBound = 2L,
        )
        assertLeadTime(
            productToken = productTokenB,
            expectedSourceVersion = 1L,
            expectedLowerBound = 3L,
            expectedUpperBound = 4L,
        )
    }

    @Test
    fun `consuming a batch keeps the latest version per key`() {
        val productToken = createProduct()

        consumer.consumeBatch(
            listOf(
                leadTimeEvent(
                    productToken,
                    version = 2L,
                    lowerBoundLeadTimeDays = 5L,
                    upperBoundLeadTimeDays = 10L,
                ),
                leadTimeEvent(
                    productToken,
                    version = 1L,
                    lowerBoundLeadTimeDays = 1L,
                    upperBoundLeadTimeDays = 2L,
                ),
            ),
        )

        assertLeadTime(
            productToken = productToken,
            expectedSourceVersion = 2L,
            expectedLowerBound = 5L,
            expectedUpperBound = 10L,
        )
    }

    private fun createProduct(): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand()
        return testSetupHelper.createProductForBrand(brandToken = brand.token).token
    }

    private fun leadTimeEvent(
        productToken: Token<PRODUCT>,
        version: Long = 1L,
        lowerBoundLeadTimeDays: Long?,
        upperBoundLeadTimeDays: Long?,
    ): ProductLeadTimeEvent = ProductLeadTimeEvent(
        version = version,
        productToken = productToken,
        lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
        upperBoundLeadTimeDays = upperBoundLeadTimeDays,
    )

    private fun assertLeadTime(
        productToken: Token<PRODUCT>,
        expectedSourceVersion: Long,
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
                assertThat(deleted).isEqualTo(expectedDeleted)
                assertThat(lowerBoundLeadTimeDays).isEqualTo(expectedLowerBound)
                assertThat(upperBoundLeadTimeDays).isEqualTo(expectedUpperBound)
            }
        }
    }
}
