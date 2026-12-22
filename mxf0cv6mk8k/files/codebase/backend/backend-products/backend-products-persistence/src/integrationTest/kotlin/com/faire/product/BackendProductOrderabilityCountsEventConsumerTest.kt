package com.faire.product

import com.faire.catalogs.products.batchCreateProductOrderabilityCounts
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOrderabilityCounts
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOrderabilityCounts
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.scenario.TestScenarioRunner
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByModule
import com.faire.test_scenario.BrandWithProductTestScenario
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@ShareInjectorByModule(moduleName = "BackendProductsPersistenceTestModule")
internal class BackendProductOrderabilityCountsEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .addOverrideModules(BackendProductsPersistenceTestModule)
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var expectedBrandToken: Token<BRAND>

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        expectedBrandToken = testScenario.brandToken
    }

    @Test
    fun `can successfully consume ProductOrderabilityCountsEvent when there is a ProductEvent consumed`() {
        val productToken = Token.generate<PRODUCT>()

        createProductAndAssertProductOrderabilityCountsDoesNotExist(
            brandToken = expectedBrandToken,
            productToken = productToken,
        )

        createAndAssertProductOrderabilityCounts(
            brandToken = expectedBrandToken,
            productToken = productToken,
            expectedSourceVersion = 1L,
            preorderableOptionsCount = 3L,
            immediatelyOrderableOptionsCount = 5L,
            expectedNoProductCreated = false,
        )

        updateAndAssertProductOrderabilityCounts(
            brandToken = expectedBrandToken,
            productToken = productToken,
            expectedSourceVersion = 2L,
            preorderableOptionsCount = 4L,
            immediatelyOrderableOptionsCount = 6L,
        )
    }

    @Test
    fun `can successfully consume ProductEvent when there is an orderability counts entity created`() {
        val productToken = Token.generate<PRODUCT>()

        createAndAssertProductOrderabilityCounts(
            brandToken = expectedBrandToken,
            productToken = productToken,
            expectedSourceVersion = 1L,
            preorderableOptionsCount = 3L,
            immediatelyOrderableOptionsCount = 5L,
            expectedNoProductCreated = true,
        )

        serviceEventFixture.createProduct(
            brandToken = expectedBrandToken,
            productToken = productToken,
        )

        assertProductOrderabilityCounts(
            brandToken = expectedBrandToken,
            productToken = productToken,
            expectedSourceVersion = 1L,
            preorderableOptionsCount = 3L,
            immediatelyOrderableOptionsCount = 5L,
        )

        serviceEventFixture.updateProduct(productToken) { event ->
            event.copy(
                name = "new name",
            )
        }

        assertProductOrderabilityCounts(
            brandToken = expectedBrandToken,
            productToken = productToken,
            expectedSourceVersion = 1L,
            preorderableOptionsCount = 3L,
            immediatelyOrderableOptionsCount = 5L,
        )
    }

    @Test
    fun `batch updates are accepted`() {
        val productOrderabilityCountsEvents = serviceEventFixture.batchCreateProductOrderabilityCounts(
            { ev ->
                ev.copy(
                    brandToken = Token.generate(),
                    productToken = Token.generate(),
                    preorderableOptionsCount = 3L,
                    immediatelyOrderableOptionsCount = 4L,
                )
            },
            { ev ->
                ev.copy(
                    brandToken = Token.generate(),
                    productToken = Token.generate(),
                    preorderableOptionsCount = 5L,
                    immediatelyOrderableOptionsCount = 6L,
                )
            },
            { ev ->
                ev.copy(
                    brandToken = Token.generate(),
                    productToken = Token.generate(),
                    preorderableOptionsCount = 7L,
                    immediatelyOrderableOptionsCount = 8L,
                )
            },
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(productOrderabilityCountsEvents).allSatisfy { event ->
                val dbBackendMutableProductOrderabilityCounts =
                    session.createYawnCriteria(DbBackendProductOrderabilityCountsTable) { counts ->
                        addEq(counts.productToken, event.productToken)
                    }.uniqueResult()!!

                with(dbBackendMutableProductOrderabilityCounts) {
                    assertThat(sourceVersion).isEqualTo(1L)
                    assertThat(brandToken).isEqualTo(event.brandToken)
                    assertThat(preorderableOptionsCount).isEqualTo(event.preorderableOptionsCount)
                    assertThat(immediatelyOrderableOptionsCount).isEqualTo(event.immediatelyOrderableOptionsCount)
                }
            }
        }
    }

    private fun createProductAndAssertProductOrderabilityCountsDoesNotExist(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    ) {
        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
        )

        assertProductOrderabilityCountsDoesNotExist(productToken)
    }

    private fun createAndAssertProductOrderabilityCounts(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        expectedSourceVersion: Long,
        preorderableOptionsCount: Long,
        immediatelyOrderableOptionsCount: Long,
        expectedNoProductCreated: Boolean,
    ) {
        serviceEventFixture.createProductOrderabilityCounts(
            brandToken = brandToken,
            productToken = productToken,
            preorderableOptionsCount = preorderableOptionsCount,
            immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductOrderabilityCounts = if (expectedNoProductCreated) {
                session.createYawnCriteria(DbBackendProductOrderabilityCountsTable) { counts ->
                    addEq(counts.productToken, productToken)
                }.uniqueResult()!!
            } else {
                val dbProduct = ProductQueries.findByToken(session, productToken)
                dbProduct.orderability.productOrderabilityCounts!!
            }

            with(dbProductOrderabilityCounts) {
                assertThat(sourceVersion).isEqualTo(expectedSourceVersion)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.preorderableOptionsCount).isEqualTo(preorderableOptionsCount)
                assertThat(this.immediatelyOrderableOptionsCount).isEqualTo(immediatelyOrderableOptionsCount)
            }
        }
    }

    private fun updateAndAssertProductOrderabilityCounts(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        expectedSourceVersion: Long,
        preorderableOptionsCount: Long,
        immediatelyOrderableOptionsCount: Long,
    ) {
        serviceEventFixture.updateProductOrderabilityCounts(productToken) { event ->
            event.copy(
                preorderableOptionsCount = preorderableOptionsCount,
                immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
            )
        }

        assertProductOrderabilityCounts(
            brandToken = brandToken,
            productToken = productToken,
            expectedSourceVersion = expectedSourceVersion,
            preorderableOptionsCount = preorderableOptionsCount,
            immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
        )
    }

    private fun assertProductOrderabilityCounts(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        expectedSourceVersion: Long,
        preorderableOptionsCount: Long,
        immediatelyOrderableOptionsCount: Long,
    ) {
        transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbProductOrderabilityCounts = dbProduct.orderability.productOrderabilityCounts!!

            with(dbProductOrderabilityCounts) {
                assertThat(sourceVersion).isEqualTo(expectedSourceVersion)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.preorderableOptionsCount).isEqualTo(preorderableOptionsCount)
                assertThat(this.immediatelyOrderableOptionsCount).isEqualTo(immediatelyOrderableOptionsCount)
            }
        }
    }

    private fun assertProductOrderabilityCountsDoesNotExist(productToken: Token<PRODUCT>) {
        transactor.callReplicaReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val dbProductOrderabilityCountsViaProduct = dbProduct.orderability.productOrderabilityCounts
            assertThat(dbProductOrderabilityCountsViaProduct).isNull()

            val dbProductOrderabilityCounts = session.createYawnCriteria(DbBackendProductOrderabilityCountsTable) { counts ->
                addEq(counts.productToken, productToken)
            }.uniqueResult()
            assertThat(dbProductOrderabilityCounts).isNull()
        }
    }
}
