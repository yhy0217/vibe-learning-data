package com.faire.client.fake

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentStrategy
import com.faire.catalogs.products.fulfillment.getProductOptionFulfillmentStrategyOrNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer:
        FakeCatalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Test
    fun `creates fulfillment strategy when none exists`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
            ),
        )

        catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
            .UpdateProductOptionFulfillmentStrategies(request)

        val createdEvent = serviceEventFixture.getProductOptionFulfillmentStrategyOrNull(productOptionToken)
        assertThat(createdEvent!!.productOptionToken).isEqualTo(productOptionToken)
        assertThat(createdEvent.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
    }

    @Test
    fun `updates existing fulfillment strategy`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        serviceEventFixture.createProductOptionFulfillmentStrategy(
            productOptionToken = productOptionToken,
            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
        )
        eventBus.clearEvents<ProductOptionFulfillmentStrategyEvent>()

        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
            ),
        )

        catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
            .UpdateProductOptionFulfillmentStrategies(request)

        val updatedEvent = serviceEventFixture.getProductOptionFulfillmentStrategyOrNull(productOptionToken)
        assertThat(updatedEvent!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)

        val publishedEvents = eventBus.takeEvents<ProductOptionFulfillmentStrategyEvent>()
        assertThat(publishedEvents).hasSize(1)
        assertThat(publishedEvents.single().fulfillmentStrategy)
            .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
    }

    @Test
    fun `skips update when strategy has not changed`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        serviceEventFixture.createProductOptionFulfillmentStrategy(
            productOptionToken = productOptionToken,
            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
        )
        eventBus.clearEvents<ProductOptionFulfillmentStrategyEvent>()

        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
            ),
        )

        catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
            .UpdateProductOptionFulfillmentStrategies(request)

        // No events should be published since the strategy didn't change
        val publishedEvents = eventBus.takeEvents<ProductOptionFulfillmentStrategyEvent>()
        assertThat(publishedEvents).isEmpty()
    }

    @Test
    fun `handles multiple updates in single request`() {
        val productOptionToken1: Token<PRODUCT_OPTION> = Token.generate()
        val productOptionToken2: Token<PRODUCT_OPTION> = Token.generate()

        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken1.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken2.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                ),
            ),
        )

        catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
            .UpdateProductOptionFulfillmentStrategies(request)

        val event1 = serviceEventFixture.getProductOptionFulfillmentStrategyOrNull(productOptionToken1)
        assertThat(event1!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)

        val event2 = serviceEventFixture.getProductOptionFulfillmentStrategyOrNull(productOptionToken2)
        assertThat(event2!!.fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
    }

    @Test
    fun `rejects empty updates`() {
        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(),
        )

        assertThatThrownBy {
            catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
                .UpdateProductOptionFulfillmentStrategies(request)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("Must provide at least one update on request.")
    }

    @Test
    fun `rejects duplicate product option tokens`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
                ),
            ),
        )

        assertThatThrownBy {
            catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
                .UpdateProductOptionFulfillmentStrategies(request)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("Duplicate product option token in request:")
    }

    @Test
    fun `rejects update with missing product option token`() {
        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = null,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
            ),
        )

        assertThatThrownBy {
            catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
                .UpdateProductOptionFulfillmentStrategies(request)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("productOptionToken is required")
    }

    @Test
    fun `rejects update with missing fulfillment strategy`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentStrategy = null,
                ),
            ),
        )

        assertThatThrownBy {
            catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
                .UpdateProductOptionFulfillmentStrategies(request)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("fulfillmentStrategy is required")
    }

    @Test
    fun `request recording works correctly when exception is configured`() {
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        val request = UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken.id,
                    fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
                ),
            ),
        )

        val testException = RuntimeException("Test exception")
        catalogsRPCServiceClient.throwException(
            CatalogsRPCServiceClient::UpdateProductOptionFulfillmentStrategies,
        ) { testException }

        assertThatThrownBy {
            catalogsRPCServiceUpdateProductOptionFulfillmentStrategiesBlockingServer
                .UpdateProductOptionFulfillmentStrategies(request)
        }.isEqualTo(testException)

        // Verify request was still recorded
        val recordedRequests = catalogsRPCServiceClient.takeRequests(
            CatalogsRPCServiceClient::UpdateProductOptionFulfillmentStrategies,
        )
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }
}
