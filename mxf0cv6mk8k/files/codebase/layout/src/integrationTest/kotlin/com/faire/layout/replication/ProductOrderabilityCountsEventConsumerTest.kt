package com.faire.layout.replication

import com.faire.catalogs.products.batchCreateProductOrderabilityCounts
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOrderabilityCounts
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.updateProductOrderabilityCounts
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbLayoutProductOrderabilityCountsTable
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductOrderabilityCountsEventConsumerTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Test
    fun `can successfully consume ProductOrderabilityCountsEvent when there is a ProductEvent consumed`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        createProductAndAssertProductOrderabilityCountsDoesNotExist(
            brandToken = brandToken,
            productToken = productToken,
        )

        createAndAssertProductOrderabilityCounts(
            brandToken = brandToken,
            productToken = productToken,
            expectedSourceVersion = 1L,
            preorderableOptionsCount = 3L,
            immediatelyOrderableOptionsCount = 5L,
            expectedNoProductCreated = false,
        )

        updateAndAssertProductOrderabilityCounts(
            brandToken = brandToken,
            productToken = productToken,
            expectedSourceVersion = 2L,
            preorderableOptionsCount = 4L,
            immediatelyOrderableOptionsCount = 6L,
        )
    }

    @Test
    fun `can successfully consume ProductEvent when there is an orderability counts entity created`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        createAndAssertProductOrderabilityCounts(
            brandToken = brandToken,
            productToken = productToken,
            expectedSourceVersion = 1L,
            preorderableOptionsCount = 3L,
            immediatelyOrderableOptionsCount = 5L,
            expectedNoProductCreated = true,
        )

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
        )

        assertProductOrderabilityCounts(
            brandToken = brandToken,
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
            brandToken = brandToken,
            productToken = productToken,
            expectedSourceVersion = 1L,
            preorderableOptionsCount = 3L,
            immediatelyOrderableOptionsCount = 5L,
        )
    }

    @Test
    fun `batch updates are accepted`() {
        val brandToken1 = Token.generate<BRAND>()
        val productToken1 = Token.generate<PRODUCT>()
        val brandToken2 = Token.generate<BRAND>()
        val productToken2 = Token.generate<PRODUCT>()
        val brandToken3 = Token.generate<BRAND>()
        val productToken3 = Token.generate<PRODUCT>()

        serviceEventFixture.createProduct(brandToken = brandToken1, productToken = productToken1)
        serviceEventFixture.createProduct(brandToken = brandToken2, productToken = productToken2)
        serviceEventFixture.createProduct(brandToken = brandToken3, productToken = productToken3)

        val productOrderabilityCountsEvents = serviceEventFixture.batchCreateProductOrderabilityCounts(
            { event ->
                event.copy(
                    brandToken = brandToken1,
                    productToken = productToken1,
                    preorderableOptionsCount = 3L,
                    immediatelyOrderableOptionsCount = 4L,
                )
            },
            { event ->
                event.copy(
                    brandToken = brandToken2,
                    productToken = productToken2,
                    preorderableOptionsCount = 5L,
                    immediatelyOrderableOptionsCount = 6L,
                )
            },
            { event ->
                event.copy(
                    brandToken = brandToken3,
                    productToken = productToken3,
                    preorderableOptionsCount = 7L,
                    immediatelyOrderableOptionsCount = 8L,
                )
            },
        )

        transactor.callPrimaryReadOnly { session ->
            for (event in productOrderabilityCountsEvents) {
                val dbCatalogProductOrderabilityCounts = session.createYawnCriteria(DbLayoutProductOrderabilityCountsTable) { row ->
                    addEq(row.productToken, event.productToken)
                }.uniqueResult()!!

                with(dbCatalogProductOrderabilityCounts) {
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
        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
            isPreorderable = true,
        )
        serviceEventFixture.createProductOrderabilityCounts(
            brandToken = brandToken,
            productToken = productToken,
            preorderableOptionsCount = preorderableOptionsCount,
            immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
        )

        var product: LayoutProduct? = null
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogProductOrderabilityCounts = if (expectedNoProductCreated) {
                session.createYawnCriteria(DbLayoutProductOrderabilityCountsTable) { row ->
                    addEq(row.productToken, productToken)
                }.uniqueResult()!!
            } else {
                val dbProduct = ProductsQueries.findByToken(session, productToken)
                product = wireAdapter.toWire(dbProduct)
                dbProduct.productOrderabilityCounts!!
            }

            with(dbCatalogProductOrderabilityCounts) {
                assertThat(sourceVersion).isEqualTo(expectedSourceVersion)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.preorderableOptionsCount).isEqualTo(preorderableOptionsCount)
                assertThat(this.immediatelyOrderableOptionsCount).isEqualTo(immediatelyOrderableOptionsCount)
            }

            val hasAtsAndPreorderOptions = dbCatalogProductOrderabilityCounts.preorderableOptionsCount != 0L
                && dbCatalogProductOrderabilityCounts.immediatelyOrderableOptionsCount != 0L

            if (product != null) {
                assertThat(product!!.hasMixedShipDates).isEqualTo(hasAtsAndPreorderOptions)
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
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductsQueries.findByToken(session, productToken)
            val dbCatalogProductOrderabilityCounts = dbProduct.productOrderabilityCounts!!

            with(dbCatalogProductOrderabilityCounts) {
                assertThat(sourceVersion).isEqualTo(expectedSourceVersion)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.preorderableOptionsCount).isEqualTo(preorderableOptionsCount)
                assertThat(this.immediatelyOrderableOptionsCount).isEqualTo(immediatelyOrderableOptionsCount)
            }
        }
    }

    private fun assertProductOrderabilityCountsDoesNotExist(productToken: Token<PRODUCT>) {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductsQueries.findByToken(session, productToken)
            val dbCatalogProductOrderabilityCountsViaDbProduct = dbProduct.productOrderabilityCounts
            assertThat(dbCatalogProductOrderabilityCountsViaDbProduct).isNull()

            val dbCatalogProductOrderabilityCounts = session.createYawnCriteria(DbLayoutProductOrderabilityCountsTable) { row ->
                addEq(row.productToken, productToken)
            }.uniqueResult()
            assertThat(dbCatalogProductOrderabilityCounts).isNull()
        }
    }
}
