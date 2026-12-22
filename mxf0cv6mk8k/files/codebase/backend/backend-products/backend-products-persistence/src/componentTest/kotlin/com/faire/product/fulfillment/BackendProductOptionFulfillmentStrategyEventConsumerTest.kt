package com.faire.product.fulfillment

import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentStrategy
import com.faire.catalogs.products.fulfillment.updateProductOptionFulfillmentStrategy
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@MiskTest(startService = true)
internal class BackendProductOptionFulfillmentStrategyEventConsumerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(DbBackendProductOptionFulfillmentStrategy::class)
        .addModules(BackendDbInfraTestModule)
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    install(ReplicatedEntityWriteEnforcerModule)
                    install(BatchEventConsumerModule.create<BackendProductOptionFulfillmentStrategyEventConsumer>())
                }
            },
        )
        .buildMiskTestModule(BackendProductOptionFulfillmentStrategyEventConsumerTest::class)

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `creates fulfillment strategy entity from event`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        serviceEventFixture.createProductOptionFulfillmentStrategy(
            productOptionToken = productOptionToken,
            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
        )

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentStrategy = BackendProductOptionFulfillmentStrategyQueries
                .findByProductOptionTokens(session, listOf(productOptionToken)).singleOrNull()

            assertThat(dbFulfillmentStrategy).isNotNull()
            assertThat(dbFulfillmentStrategy!!.productOptionToken).isEqualTo(productOptionToken)
            assertThat(dbFulfillmentStrategy.fulfillmentStrategy)
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        }
    }

    @Test
    fun `updates fulfillment strategy entity from event`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        serviceEventFixture.createProductOptionFulfillmentStrategy(
            productOptionToken = productOptionToken,
            fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND,
        )

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentStrategy = BackendProductOptionFulfillmentStrategyQueries
                .findByProductOptionTokens(session, listOf(productOptionToken)).singleOrNull()!!

            assertThat(dbFulfillmentStrategy.fulfillmentStrategy)
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
        }

        serviceEventFixture.updateProductOptionFulfillmentStrategy(
            productOptionToken = productOptionToken,
        ) { event ->
            event.copy(fulfillmentStrategy = ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        }

        transactor.callReplicaReadOnly { session ->
            val dbFulfillmentStrategy = BackendProductOptionFulfillmentStrategyQueries
                .findByProductOptionTokens(session, listOf(productOptionToken)).singleOrNull()!!

            assertThat(dbFulfillmentStrategy.fulfillmentStrategy)
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        }
    }
}
