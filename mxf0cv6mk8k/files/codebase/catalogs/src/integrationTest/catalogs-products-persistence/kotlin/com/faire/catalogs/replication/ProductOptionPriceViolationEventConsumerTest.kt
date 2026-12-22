package com.faire.catalogs.replication

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.products.createProductOptionPriceViolation
import com.faire.products.updateProductOptionPriceViolation
import com.faire.proto.data.Product
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.pricing_parity.ViolationState.DELISTED
import com.faire.proto.pricing_parity.ViolationState.IN_REVIEW
import com.faire.proto.pricing_parity.ViolationState.RESOLVED
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionPriceViolationEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandToken: Token<BRAND>
    private lateinit var adminUserTester: AdminUserTester
    private lateinit var product1: Product
    private lateinit var productToken1: Token<PRODUCT>
    private lateinit var productOptionToken1: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        adminUserTester = adminUserTesterFactory.create()

        brandToken = brandBuilderProvider.get().build().token
        product1 = productBuilderProvider.get().build(brandToken)
        productToken1 = product1.token!!.toToken()
        productOptionToken1 = product1.getDefaultOption().token!!.toToken()

        transactor.callPrimaryReadOnly { session: ReadSession ->
            val dbProduct = ProductQueries.findByToken(session, productToken1)

            assertThat(dbProduct.states.state).isEqualTo(FOR_SALE)
        }
    }

    @Test
    fun `syncing a delist violation cause a product NOT_FOR_SALE replication event`() {
        eventBus.clearEvents<ProductEvent>()

        serviceEventFixture.createProductOptionPriceViolation(
            productToken = productToken1,
            productOptionToken = productOptionToken1,
            violationState = DELISTED,
        )
        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(state).isEqualTo(NOT_FOR_SALE)
        }
    }

    @Test
    fun `syncing a in_review violation still have the product in NOT_FOR_SALE`() {
        val priceViolationDelistEvent = serviceEventFixture.createProductOptionPriceViolation(
            productToken = productToken1,
            productOptionToken = productOptionToken1,
            violationState = DELISTED,
        )
        eventBus.clearEvents<ProductEvent>()

        serviceEventFixture.updateProductOptionPriceViolation(priceViolationDelistEvent.token) { newEvent ->
            newEvent.copy(
                violationState = IN_REVIEW,
            )
        }
        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(state).isEqualTo(NOT_FOR_SALE)
        }
    }

    @Test
    fun `syncing a resolved violation changes the product back to FOR_SALE`() {
        val priceViolationDelistEvent = serviceEventFixture.createProductOptionPriceViolation(
            productToken = productToken1,
            productOptionToken = productOptionToken1,
            violationState = DELISTED,
        )

        serviceEventFixture.updateProductOptionPriceViolation(priceViolationDelistEvent.token) { newEvent ->
            newEvent.copy(
                violationState = IN_REVIEW,
            )
        }
        eventBus.clearEvents<ProductEvent>()

        serviceEventFixture.updateProductOptionPriceViolation(priceViolationDelistEvent.token) { newEvent ->
            newEvent.copy(
                violationState = RESOLVED,
            )
        }
        with(eventBus.takeEvents<ProductEvent>().single()) {
            assertThat(state).isEqualTo(FOR_SALE)
        }
    }
}
