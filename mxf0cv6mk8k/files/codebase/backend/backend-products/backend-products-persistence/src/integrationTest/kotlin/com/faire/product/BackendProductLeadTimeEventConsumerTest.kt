package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductLeadTime
import com.faire.catalogs.products.updateProductLeadTime
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductLeadTimeEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var sourceProductToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token!!.toToken()
        sourceProductToken = Token.generate()
        serviceEventFixture.createProduct(brandToken, productToken = sourceProductToken)
    }

    @Test
    fun `replicates product lead time`() {
        serviceEventFixture.createProductLeadTime(
            productToken = sourceProductToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        transactor.callReplicaReadOnly { session ->
            val dbLeadTime = findLeadTime(session)!!

            with(dbLeadTime) {
                assertThat(productToken).isEqualTo(sourceProductToken)
                assertThat(lowerBoundLeadTimeDays).isEqualTo(3L)
                assertThat(upperBoundLeadTimeDays).isEqualTo(7L)
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `replicates product lead time with only one bound set`() {
        serviceEventFixture.createProductLeadTime(
            productToken = sourceProductToken,
            lowerBoundLeadTimeDays = null,
            upperBoundLeadTimeDays = 5L,
        )

        transactor.callReplicaReadOnly { session ->
            val dbLeadTime = findLeadTime(session)!!

            with(dbLeadTime) {
                assertThat(lowerBoundLeadTimeDays).isNull()
                assertThat(upperBoundLeadTimeDays).isEqualTo(5L)
            }
        }
    }

    @Test
    fun `updates product lead time`() {
        serviceEventFixture.createProductLeadTime(
            productToken = sourceProductToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        transactor.callReplicaReadOnly { session ->
            val dbLeadTime = findLeadTime(session)!!
            assertThat(dbLeadTime.lowerBoundLeadTimeDays).isEqualTo(3L)
            assertThat(dbLeadTime.upperBoundLeadTimeDays).isEqualTo(7L)
        }

        serviceEventFixture.updateProductLeadTime(productToken = sourceProductToken) { event ->
            event.copy(lowerBoundLeadTimeDays = 4L, upperBoundLeadTimeDays = 10L)
        }

        transactor.callReplicaReadOnly { session ->
            val dbLeadTime = findLeadTime(session)!!
            assertThat(dbLeadTime.lowerBoundLeadTimeDays).isEqualTo(4L)
            assertThat(dbLeadTime.upperBoundLeadTimeDays).isEqualTo(10L)
            assertThat(dbLeadTime.sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `deleted=true event marks replica deleted and preserves bounds`() {
        serviceEventFixture.createProductLeadTime(
            productToken = sourceProductToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken = sourceProductToken) { event ->
            event.copy(deleted = true, lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L)
        }

        transactor.callReplicaReadOnly { session ->
            val dbLeadTime = findLeadTime(session)!!
            assertThat(dbLeadTime.deleted).isTrue()
            assertThat(dbLeadTime.lowerBoundLeadTimeDays).isEqualTo(3L)
            assertThat(dbLeadTime.upperBoundLeadTimeDays).isEqualTo(7L)
            assertThat(dbLeadTime.sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `deleted=false event restores bounds in replica`() {
        serviceEventFixture.createProductLeadTime(
            productToken = sourceProductToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken = sourceProductToken) { event ->
            event.copy(deleted = true, lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L)
        }

        serviceEventFixture.updateProductLeadTime(productToken = sourceProductToken) { event ->
            event.copy(deleted = false, lowerBoundLeadTimeDays = 5L, upperBoundLeadTimeDays = 10L)
        }

        transactor.callReplicaReadOnly { session ->
            val dbLeadTime = findLeadTime(session)!!
            assertThat(dbLeadTime.deleted).isFalse()
            assertThat(dbLeadTime.lowerBoundLeadTimeDays).isEqualTo(5L)
            assertThat(dbLeadTime.upperBoundLeadTimeDays).isEqualTo(10L)
            assertThat(dbLeadTime.sourceVersion).isEqualTo(3L)
        }
    }

    @Test
    fun `deleted rows are excluded from read-path query`() {
        serviceEventFixture.createProductLeadTime(
            productToken = sourceProductToken,
            lowerBoundLeadTimeDays = 3L,
            upperBoundLeadTimeDays = 7L,
        )

        serviceEventFixture.updateProductLeadTime(productToken = sourceProductToken) { event ->
            event.copy(deleted = true, lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 7L)
        }

        transactor.callReplicaReadOnly { session ->
            val result = BackendProductLeadTimeQueries.findByProductTokens(session, listOf(sourceProductToken))
            assertThat(result).isEmpty()
        }
    }

    private fun findLeadTime(session: ReadSession): DbBackendProductLeadTime? {
        return session.createYawnCriteria(DbBackendProductLeadTimeTable) { leadTime ->
            addEq(leadTime.productToken, sourceProductToken)
        }.uniqueResult()
    }
}
