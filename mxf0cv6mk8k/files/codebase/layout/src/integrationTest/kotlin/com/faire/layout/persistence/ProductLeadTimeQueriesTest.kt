package com.faire.layout.persistence

import com.faire.catalogs.products.createProductLeadTime
import com.faire.catalogs.products.updateProductLeadTime
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class ProductLeadTimeQueriesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `findByProductTokens returns only the requested products`() {
        val productToken = createProduct()
        val otherProductToken = createProduct()
        createLeadTime(productToken, lowerBoundLeadTimeDays = 12L, upperBoundLeadTimeDays = 15L)
        createLeadTime(otherProductToken, lowerBoundLeadTimeDays = 1L, upperBoundLeadTimeDays = 3L)

        transactor.callReplicaReadOnly { session ->
            val leadTimesByProductToken = ProductLeadTimeQueries.findByProductTokens(session, listOf(productToken))

            assertThat(leadTimesByProductToken.keys).containsExactly(productToken)
            with(leadTimesByProductToken.getValue(productToken)) {
                assertThat(lowerBoundLeadTimeDays).isEqualTo(12L)
                assertThat(upperBoundLeadTimeDays).isEqualTo(15L)
            }
        }
    }

    @Test
    fun `findByProductTokens excludes deleted rows`() {
        val productToken = createProduct()
        createLeadTime(productToken, lowerBoundLeadTimeDays = 12L, upperBoundLeadTimeDays = 15L)
        serviceEventFixture.updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(deleted = true)
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductLeadTimeQueries.findByProductTokens(session, listOf(productToken))).isEmpty()
        }
    }

    @Test
    fun `findByProductTokens returns rows with only one bound set`() {
        val productToken = createProduct()
        createLeadTime(productToken, lowerBoundLeadTimeDays = 12L, upperBoundLeadTimeDays = null)

        transactor.callReplicaReadOnly { session ->
            with(ProductLeadTimeQueries.findByProductTokens(session, listOf(productToken)).getValue(productToken)) {
                assertThat(lowerBoundLeadTimeDays).isEqualTo(12L)
                assertThat(upperBoundLeadTimeDays).isNull()
            }
        }
    }

    @Test
    fun `findByProductTokens returns an empty map when no product tokens are requested`() {
        transactor.callReplicaReadOnly { session ->
            assertThat(ProductLeadTimeQueries.findByProductTokens(session, listOf())).isEmpty()
        }
    }

    private fun createProduct(): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand()
        return testSetupHelper.createProductForBrand(brandToken = brand.token).token
    }

    private fun createLeadTime(
        productToken: Token<PRODUCT>,
        lowerBoundLeadTimeDays: Long?,
        upperBoundLeadTimeDays: Long?,
    ) {
        serviceEventFixture.createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
    }
}
