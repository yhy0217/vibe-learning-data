package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.prepack.ProductCollectionEvent.ItemForCatalogSync
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.proto.InternalBulkDeletePrepacksRequest
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalBulkDeletePrepacksBlockingServer:
        FakeCatalogsRPCServiceInternalBulkDeletePrepacksBlockingServer

    @Inject
    private lateinit var replicationBasedProductBuilder: ReplicationBasedProductBuilder

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `bulk delete prepacks sets state deleted and emits event`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = replicationBasedProductBuilder.build(brandToken)

        val prepackEvent = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            state = ProductCollection.State.PUBLISHED,
            items = listOf(
                ItemForCatalogSync(
                    token = Token.generate(),
                    productToken = product.token!!.toToken(),
                    productOptionToken = product.options.single().token!!.toToken(),
                    quantity = 1,
                    ordering = 1,
                ),
            ),
        )
        eventBus.clearEvents<ProductCollectionEvent>()

        val request = InternalBulkDeletePrepacksRequest(prepackTokens = listOf(prepackEvent.token.id))
        catalogsRPCServiceInternalBulkDeletePrepacksBlockingServer.InternalBulkDeletePrepacks(request)

        val published = eventBus.takeEvents<ProductCollectionEvent>().single()
        with(published) {
            assertThat(token).isEqualTo(prepackEvent.token)
            assertThat(state).isEqualTo(ProductCollection.State.DELETED)
        }
    }
}
