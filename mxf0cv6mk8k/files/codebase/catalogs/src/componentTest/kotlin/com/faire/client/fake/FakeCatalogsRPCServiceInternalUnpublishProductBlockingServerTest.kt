package com.faire.client.fake

import com.faire.api.isNotFound
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalUnpublishProductBlockingServer
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.singleProductOrNull
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalUnpublishProductRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Product.LifecycleState
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceInternalUnpublishProductBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var catalogsRPCServiceInternalUnpublishProductBlockingServer:
        FakeCatalogsRPCServiceInternalUnpublishProductBlockingServer

    @Inject
    @field:Named("CatalogRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Test
    fun `unpublishing a published product sets its lifecycle state to UNPUBLISHED`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
            lifecycleState = LifecycleState.PUBLISHED,
        )
        serviceEventFixture.createProductVariationMap(productToken = productToken, brandToken = brandToken)
        eventBus.takeEvents<ProductEvent>()

        catalogsRPCServiceInternalUnpublishProductBlockingServer.InternalUnpublishProduct(
            InternalUnpublishProductRequest(productToken = productToken.id),
        )

        assertThat(serviceEventFixture.singleProductOrNull(productToken)?.lifecycleState)
            .isEqualTo(LifecycleState.UNPUBLISHED)
        assertThat(eventBus.takeEvents<ProductEvent>()).hasSize(1)
    }

    @Test
    fun `unpublishing a non-existent product throws notFound`() {
        val productToken = Token.generate<PRODUCT>()

        assertThatThrownBy {
            catalogsRPCServiceInternalUnpublishProductBlockingServer.InternalUnpublishProduct(
                InternalUnpublishProductRequest(productToken = productToken.id),
            )
        }.isNotFound()

        assertThat(eventBus.takeEvents<ProductEvent>()).isEmpty()
    }

    @Test
    fun `unpublishing an already non-published product does not change its state`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
            lifecycleState = LifecycleState.UNPUBLISHED,
        )
        serviceEventFixture.createProductVariationMap(productToken = productToken, brandToken = brandToken)
        eventBus.takeEvents<ProductEvent>()

        catalogsRPCServiceInternalUnpublishProductBlockingServer.InternalUnpublishProduct(
            InternalUnpublishProductRequest(productToken = productToken.id),
        )

        assertThat(serviceEventFixture.singleProductOrNull(productToken)?.lifecycleState)
            .isEqualTo(LifecycleState.UNPUBLISHED)
        assertThat(eventBus.takeEvents<ProductEvent>()).isEmpty()
    }

    @Test
    fun `request recorder captures the request`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = productToken,
            lifecycleState = LifecycleState.PUBLISHED,
        )
        serviceEventFixture.createProductVariationMap(productToken = productToken, brandToken = brandToken)

        val request = InternalUnpublishProductRequest(productToken = productToken.id)

        catalogsRPCServiceInternalUnpublishProductBlockingServer.InternalUnpublishProduct(request)

        val recordedRequests = requestRecorder.takeRequests(CatalogsRPCServiceClient::InternalUnpublishProduct)
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }
}
