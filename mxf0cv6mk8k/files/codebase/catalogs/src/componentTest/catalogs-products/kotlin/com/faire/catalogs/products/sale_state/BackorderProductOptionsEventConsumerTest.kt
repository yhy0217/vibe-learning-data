package com.faire.catalogs.products.sale_state

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BackorderProductOptionsEvent
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.sale_state.backorders.events.BackorderProductOptionsEventConsumer
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SMALL_VARIATION = ProductVariation(name = "Size", value_ = "S")
private val MEDIUM_VARIATION = ProductVariation(name = "Size", value_ = "M")

private object BackorderProductOptionsEventConsumerTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.RETAILER_BACKORDERS)
internal class BackorderProductOptionsEventConsumerTest {
    @MiskTestModule
    private val module = BackorderProductOptionsEventConsumerTestModule

    @Inject
    private lateinit var consumer: BackorderProductOptionsEventConsumer

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `backorder event for an option that is now pre-order does not fail`() {
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(SMALL_VARIATION), PREORDER)
            .build(brand)
        val productToken = productTokenOf(product)
        val optionToken = optionTokenOf(product)

        assertThatCode {
            consumeBackorder(productToken, mapOf(optionToken to backorderUntilDate()))
        }.doesNotThrowAnyException()

        assertSkipped(optionToken)
    }

    @Test
    fun `backorder event still backorders an immediate option`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .addOrderabilityProductOption(listOf(SMALL_VARIATION), IMMEDIATE) {
                lifecycleState(UNPUBLISHED)
            }
            .build(brand)
        val productToken = productTokenOf(product)
        val optionToken = optionTokenOf(product)
        val backorderUntilDate = backorderUntilDate()

        assertUnpublished(optionToken)

        consumeBackorder(productToken, mapOf(optionToken to backorderUntilDate))

        assertBackordered(optionToken, backorderUntilDate)
    }

    @Test
    fun `backorder event skips a pre-order option without skipping an immediate option on the same product`() {
        val product = productBuilderProvider.get()
            .addOrderabilityProductOption(listOf(SMALL_VARIATION), PREORDER)
            .addOrderabilityProductOption(listOf(MEDIUM_VARIATION), IMMEDIATE) {
                lifecycleState(UNPUBLISHED)
            }
            .build(brand)
        val productToken = productTokenOf(product)
        val preorderOptionToken = optionTokenOf(product) { it.orderabilityType == PREORDER }
        val immediateOptionToken = optionTokenOf(product) { it.orderabilityType == IMMEDIATE }
        val backorderUntilDate = backorderUntilDate()

        assertUnpublished(immediateOptionToken)

        consumeBackorder(
            productToken,
            mapOf(
                preorderOptionToken to backorderUntilDate,
                immediateOptionToken to backorderUntilDate,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            assertThat(dbProduct.orderability.isPreorderable).isTrue()
        }
        assertSkipped(preorderOptionToken)
        assertBackordered(immediateOptionToken, backorderUntilDate)
    }

    private fun productTokenOf(product: Product): Token<PRODUCT> = product.token!!.toToken()

    private fun optionTokenOf(
        product: Product,
        predicate: (ProductOption) -> Boolean = { true },
    ): Token<PRODUCT_OPTION> {
        return product.options.single(predicate).token!!.toToken()
    }

    private fun assertSkipped(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimaryReadOnly { session ->
            with(ProductOptionQueries.findByToken(session, optionToken)) {
                assertThat(orderability.orderabilityType).isEqualTo(PREORDER)
                assertThat(states.backorderedUntilDate).isNull()
            }
        }
    }

    private fun assertBackordered(optionToken: Token<PRODUCT_OPTION>, backorderUntilDate: DateTime) {
        transactor.callPrimaryReadOnly { session ->
            with(ProductOptionQueries.findByToken(session, optionToken)) {
                assertThat(orderability.orderabilityType).isEqualTo(IMMEDIATE)
                assertThat(states.lifecycleState).isEqualTo(PUBLISHED)
                assertThat(states.state).isEqualTo(SALES_PAUSED)
                assertThat(states.backorderedUntilDate).isEqualTo(backorderUntilDate)
            }
        }
    }

    private fun assertUnpublished(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductOptionQueries.findByToken(session, optionToken).states.lifecycleState)
                .isEqualTo(UNPUBLISHED)
        }
    }

    private fun backorderUntilDate(): DateTime = clock.currentDateTime().plusDays(7).withTimeAtStartOfDay()

    private fun consumeBackorder(productToken: Token<PRODUCT>, options: Map<Token<PRODUCT_OPTION>, DateTime>) {
        consumer.consumeBatch(
            listOf(
                BackorderProductOptionsEvent(
                    brandToken = brand.token,
                    productToken = productToken,
                    options = options,
                ),
            ),
        )
    }
}
