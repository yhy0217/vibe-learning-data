package com.faire.client.fake

import com.faire.api.isNotFound
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.client.fake.FakeCatalogsRemoveProductImageBlockingServer
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Image
import com.faire.proto.products.RemoveProductImageRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRemoveProductImageBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRemoveProductImageBlockingServer: FakeCatalogsRemoveProductImageBlockingServer

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Test
    fun `removes specified image from product and emits event`() {
        val brandToken: Token<BRAND> = Token.generate()
        val imageToKeep = Image(
            token = Token.generate<IMAGE>().id,
            type = Image.Type.HERO,
            url = "https://example.com/keep-image.jpg",
            altText = "Keep Image",
        )
        val imageToRemove = Image(
            token = Token.generate<IMAGE>().id,
            type = Image.Type.PRODUCT,
            url = "https://example.com/remove-image.jpg",
            altText = "Remove Image",
        )

        val productEvent = serviceEventFixture.createProduct(
            brandToken = brandToken,
            images = listOf(imageToKeep, imageToRemove),
        )
        eventBus.clearEvents<ProductEvent>()

        val request = RemoveProductImageRequest(
            productToken = productEvent.token.id,
            imageToken = imageToRemove.token!!,
        )

        catalogsRemoveProductImageBlockingServer.RemoveProductImage(request)

        val published = eventBus.takeEvents<ProductEvent>().single()
        with(published) {
            assertThat(token).isEqualTo(productEvent.token)
            assertThat(brandToken).isEqualTo(brandToken)
            assertThat(images).hasSize(1)
            assertThat(images.single().token).isEqualTo(imageToKeep.token)
            assertThat(images.single().url).isEqualTo(imageToKeep.url)
        }
    }

    @Test
    fun `removing non-existent image throws NotFound`() {
        val brandToken: Token<BRAND> = Token.generate()
        val existingImage = Image(
            token = Token.generate<IMAGE>().id,
            type = Image.Type.HERO,
            url = "https://example.com/existing-image.jpg",
            altText = "Existing Image",
        )

        val productEvent = serviceEventFixture.createProduct(
            brandToken = brandToken,
            images = listOf(existingImage),
        )
        eventBus.clearEvents<ProductEvent>()

        val nonExistentImageToken = Token.generate<IMAGE>()
        val request = RemoveProductImageRequest(
            productToken = productEvent.token.id,
            imageToken = nonExistentImageToken.id,
        )

        assertThatThrownBy {
            catalogsRemoveProductImageBlockingServer.RemoveProductImage(request)
        }.isNotFound()

        val published = eventBus.takeEvents<ProductEvent>()
        assertThat(published).isEmpty() // No event should be published
    }

    @Test
    fun `request recording works correctly when exception is configured`() {
        val brandToken: Token<BRAND> = Token.generate()
        val imageToken = Token.generate<IMAGE>()
        val productEvent = serviceEventFixture.createProduct(
            brandToken = brandToken,
            images = listOf(),
        )

        val request = RemoveProductImageRequest(
            productToken = productEvent.token.id,
            imageToken = imageToken.id,
        )

        val testException = RuntimeException("Test exception")
        catalogsRPCServiceClient.throwException(CatalogsRPCServiceClient::RemoveProductImage) { testException }

        assertThatThrownBy {
            catalogsRemoveProductImageBlockingServer.RemoveProductImage(request)
        }.isEqualTo(testException)

        // Verify request was still recorded
        val recordedRequests = catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::RemoveProductImage)
        assertThat(recordedRequests).hasSize(1)
        assertThat(recordedRequests[0]).isEqualTo(request)
    }
}
