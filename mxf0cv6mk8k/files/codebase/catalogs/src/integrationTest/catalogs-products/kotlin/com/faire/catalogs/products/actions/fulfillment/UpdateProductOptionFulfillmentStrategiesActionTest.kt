package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcInvalidArgumentContaining
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategyTable
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DeletePublishableEntityQueryInterceptor
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class UpdateProductOptionFulfillmentStrategiesActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var deletePublishableEntityQueryInterceptor: DeletePublishableEntityQueryInterceptor

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `empty request returns bad request`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProductOptionFulfillmentStrategies()
                .executeBlocking(UpdateProductOptionFulfillmentStrategiesRequest())
        }.isGrpcInvalidArgument()
    }

    @Test
    fun `creates new fulfillment strategy record and update`() {
        val productOptionToken = product.options.first().token!!
        val optionToken = productOptionToken.toToken<PRODUCT_OPTION>()
        deleteFulfillmentStrategyRows(listOf(productOptionToken))

        transactor.callPrimaryReadOnly { session ->
            val originalDbRecord = findFulfillmentStrategy(session, productOptionToken)
            assertThat(originalDbRecord).isNull()
        }
        eventBus.clearEvents<ProductOptionFulfillmentStrategyEvent>()

        val response = catalogsRPCServiceClient.UpdateProductOptionFulfillmentStrategies()
            .executeBlocking(
                UpdateProductOptionFulfillmentStrategiesRequest(
                    updates = listOf(
                        UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                            productOptionToken = productOptionToken,
                            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                        ),
                    ),
                ),
            )

        assertThat(response).isNotNull()
        val createdVersion = assertFulfillmentStrategyEvent(optionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)

        transactor.callPrimaryReadOnly { session ->
            val dbRecord = findFulfillmentStrategy(session, productOptionToken)
            assertThat(dbRecord).isNotNull()
            assertThat(dbRecord!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
            assertThat(dbRecord.productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
        }

        catalogsRPCServiceClient.UpdateProductOptionFulfillmentStrategies()
            .executeBlocking(
                UpdateProductOptionFulfillmentStrategiesRequest(
                    updates = listOf(
                        UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                            productOptionToken = productOptionToken,
                            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                        ),
                    ),
                ),
            )

        val updatedVersion = assertFulfillmentStrategyEvent(optionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
        assertThat(updatedVersion).isGreaterThan(createdVersion)

        transactor.callPrimaryReadOnly { session ->
            val dbRecord = findFulfillmentStrategy(session, productOptionToken)
            assertThat(dbRecord).isNotNull()
            assertThat(dbRecord!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
        }
    }

    @Test
    fun `updates multiple product options in single request`() {
        // Create a product with multiple options
        val productWithMultipleOptions = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val option1Token = productWithMultipleOptions.options[0].token!!
        val option2Token = productWithMultipleOptions.options[1].token!!

        catalogsRPCServiceClient.UpdateProductOptionFulfillmentStrategies()
            .executeBlocking(
                UpdateProductOptionFulfillmentStrategiesRequest(
                    updates = listOf(
                        UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                            productOptionToken = option1Token,
                            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                        ),
                        UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                            productOptionToken = option2Token,
                            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                        ),
                    ),
                ),
            )

        transactor.callPrimaryReadOnly { session ->
            val dbRecord1 = findFulfillmentStrategy(session, option1Token)
            val dbRecord2 = findFulfillmentStrategy(session, option2Token)

            assertThat(dbRecord1!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
            assertThat(dbRecord2!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
        }
    }

    @Test
    fun `raises error on duplicate product option tokens`() {
        val productOptionToken = product.options.first().token!!

        assertThatThrownBy {
            catalogsRPCServiceClient.UpdateProductOptionFulfillmentStrategies()
                .executeBlocking(
                    UpdateProductOptionFulfillmentStrategiesRequest(
                        updates = listOf(
                            UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                                productOptionToken = productOptionToken,
                                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                            ),
                            UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                                productOptionToken = productOptionToken,
                                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                            ),
                        ),
                    ),
                )
        }.isGrpcInvalidArgumentContaining("Duplicate product option token")
    }

    @Test
    fun `idempotent - updating same value twice succeeds`() {
        val productOptionToken = product.options.first().token!!

        repeat(2) {
            catalogsRPCServiceClient.UpdateProductOptionFulfillmentStrategies()
                .executeBlocking(
                    UpdateProductOptionFulfillmentStrategiesRequest(
                        updates = listOf(
                            UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                                productOptionToken = productOptionToken,
                                fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                            ),
                        ),
                    ),
                )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbRecord = findFulfillmentStrategy(session, productOptionToken)
            assertThat(dbRecord!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        }
    }

    private fun assertFulfillmentStrategyEvent(
        expectedOptionToken: Token<PRODUCT_OPTION>,
        expectedStrategy: ProductOptionFulfillmentStrategy,
    ): Long {
        val events = eventBus.takeEvents<ProductOptionFulfillmentStrategyEvent>()
        assertThat(events).hasSize(1)
        return with(events.single()) {
            assertThat(productOptionToken).isEqualTo(expectedOptionToken)
            assertThat(fulfillmentStrategy).isEqualTo(expectedStrategy)
            version
        }
    }

    private fun findFulfillmentStrategy(session: ReadSession, productOptionToken: String): DbCatalogProductOptionFulfillmentStrategy? {
        return session.createYawnCriteria(DbCatalogProductOptionFulfillmentStrategyTable) { entity ->
            addEq(entity.productOptionToken, productOptionToken.toToken<PRODUCT_OPTION>())
        }.uniqueResult()
    }

    private fun deleteFulfillmentStrategyRows(productOptionTokens: List<String>) {
        transactor.callPrimary { session ->
            ProductOptionFulfillmentStrategyQueries.findByOptionTokens(
                session = session,
                tokens = productOptionTokens.map { it.toToken<PRODUCT_OPTION>() },
            ).forEach { deletePublishableEntityQueryInterceptor.temporarilyDisableForTest { session.delete(it) } }
        }
    }
}
