package com.faire.product.fulfillment

import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentPreferences
import com.faire.catalogs.products.fulfillment.updateProductOptionFulfillmentPreferences
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.replication.ReplicatedEntityWriteEnforcerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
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
internal class BackendProductOptionFulfillmentPreferencesEventConsumerTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(DbBackendProductOptionFulfillmentPreferences::class)
        .addModules(BackendDbInfraTestModule)
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    install(ReplicatedEntityWriteEnforcerModule)
                    install(BatchEventConsumerModule.create<BackendProductOptionFulfillmentPreferencesEventConsumer>())
                }
            },
        )
        .buildMiskTestModule(BackendProductOptionFulfillmentPreferencesEventConsumerTest::class)

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `creates fulfillment preferences entity from event`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        serviceEventFixture.createProductOptionFulfillmentPreferences(
            productOptionToken = productOptionToken,
            productToken = Token.generate<PRODUCT>(),
            brandToken = Token.generate<BRAND>(),
        )

        assertThat(findSourceVersions(productOptionToken)).isEqualTo(mapOf(productOptionToken to 1L))
    }

    @Test
    fun `updates fulfillment preferences entity from event`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()

        serviceEventFixture.createProductOptionFulfillmentPreferences(
            productOptionToken = productOptionToken,
            productToken = Token.generate<PRODUCT>(),
            brandToken = Token.generate<BRAND>(),
        )

        serviceEventFixture.updateProductOptionFulfillmentPreferences(productOptionToken) { event ->
            event.copy(version = 2L)
        }

        assertThat(findSourceVersions(productOptionToken)).isEqualTo(mapOf(productOptionToken to 2L))
    }

    private fun findSourceVersions(productOptionToken: Token<PRODUCT_OPTION>) =
        transactor.callReplicaReadOnly { session ->
            BackendProductOptionFulfillmentPreferencesQueries
                .findByProductOptionTokens(session, listOf(productOptionToken))
                .associate { it.productOptionToken to it.sourceVersion }
        }
}
