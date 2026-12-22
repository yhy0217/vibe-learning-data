package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.prepack.ProductCollectionEvent.ItemForCatalogSync
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.proto.InternalBulkUpdatePrepacksRequest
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
internal class FakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer:
        FakeCatalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer

    @Inject
    private lateinit var replicationBasedProductBuilder: ReplicationBasedProductBuilder

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `bulk update prepacks updates state and emits event`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = replicationBasedProductBuilder.build(brandToken)

        val prepackEvent = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Original Name",
            description = "Original Description",
            state = ProductCollection.State.DRAFT,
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

        val request = InternalBulkUpdatePrepacksRequest(
            prepacks = listOf(
                ProductCollection(
                    token = prepackEvent.token.id,
                    state = ProductCollection.State.PUBLISHED,
                ),
            ),
        )
        val response = catalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer.InternalBulkUpdatePrepacks(request)

        val updatedEvent = eventBus.takeEvents<ProductCollectionEvent>().single()
        with(updatedEvent) {
            assertThat(token).isEqualTo(prepackEvent.token)
            assertThat(state).isEqualTo(ProductCollection.State.PUBLISHED)
            assertThat(extraDataForCatalogSync!!.name).isEqualTo("Original Name") // Unchanged
            assertThat(description).isEqualTo("Original Description") // Unchanged
        }

        // Verify response contains updated prepack
        assertThat(response.prepacks).hasSize(1)
        with(response.prepacks.single()) {
            assertThat(token).isEqualTo(prepackEvent.token.id)
            assertThat(state).isEqualTo(ProductCollection.State.PUBLISHED)
        }
    }

    @Test
    fun `bulk update prepacks updates name and description`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = replicationBasedProductBuilder.build(brandToken)

        val prepackEvent = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Original Name",
            description = "Original Description",
            state = ProductCollection.State.ARCHIVED,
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

        val request = InternalBulkUpdatePrepacksRequest(
            prepacks = listOf(
                ProductCollection(
                    token = prepackEvent.token.id,
                    name = "Updated Name",
                    description = "Updated Description",
                ),
            ),
        )
        val response = catalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer.InternalBulkUpdatePrepacks(request)

        val updatedEvent = eventBus.takeEvents<ProductCollectionEvent>().single()
        with(updatedEvent) {
            assertThat(token).isEqualTo(prepackEvent.token)
            assertThat(state).isEqualTo(ProductCollection.State.ARCHIVED) // Unchanged
            assertThat(extraDataForCatalogSync!!.name).isEqualTo("Updated Name")
            assertThat(description).isEqualTo("Updated Description")
        }

        // Verify response contains updated prepack
        assertThat(response.prepacks).hasSize(1)
        with(response.prepacks.single()) {
            assertThat(token).isEqualTo(prepackEvent.token.id)
            assertThat(name).isEqualTo("Updated Name")
            assertThat(description).isEqualTo("Updated Description")
        }
    }

    @Test
    fun `bulk update prepacks updates bundle and hasPreorders`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = replicationBasedProductBuilder.build(brandToken)

        val prepackEvent = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Test Prepack",
            bundle = ProductCollection.CollectionBundle.STORE_TYPE,
            hasPreorders = false,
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

        val request = InternalBulkUpdatePrepacksRequest(
            prepacks = listOf(
                ProductCollection(
                    token = prepackEvent.token.id,
                    collectionBundle = ProductCollection.CollectionBundle.COLLECTION_BUNDLE_UNKNOWN,
                    hasPreorders = true,
                ),
            ),
        )
        val response = catalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer.InternalBulkUpdatePrepacks(request)

        val updatedEvent = eventBus.takeEvents<ProductCollectionEvent>().single()
        with(updatedEvent) {
            assertThat(token).isEqualTo(prepackEvent.token)
            assertThat(extraDataForCatalogSync!!.bundle).isEqualTo(ProductCollection.CollectionBundle.COLLECTION_BUNDLE_UNKNOWN)
            assertThat(extraDataForCatalogSync!!.hasPreorders).isTrue()
        }

        // Verify response contains updated prepack
        assertThat(response.prepacks).hasSize(1)
        with(response.prepacks.single()) {
            assertThat(token).isEqualTo(prepackEvent.token.id)
            assertThat(collectionBundle).isEqualTo(ProductCollection.CollectionBundle.COLLECTION_BUNDLE_UNKNOWN)
            assertThat(hasPreorders).isTrue()
        }
    }

    @Test
    fun `bulk update multiple prepacks`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = replicationBasedProductBuilder.build(brandToken)

        val prepackEvent1 = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Prepack 1",
            state = ProductCollection.State.DRAFT,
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

        val prepackEvent2 = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Prepack 2",
            state = ProductCollection.State.ARCHIVED,
            items = listOf(
                ItemForCatalogSync(
                    token = Token.generate(),
                    productToken = product.token!!.toToken(),
                    productOptionToken = product.options.single().token!!.toToken(),
                    quantity = 2,
                    ordering = 1,
                ),
            ),
        )
        eventBus.clearEvents<ProductCollectionEvent>()

        val request = InternalBulkUpdatePrepacksRequest(
            prepacks = listOf(
                ProductCollection(
                    token = prepackEvent1.token.id,
                    name = "Updated Prepack 1",
                    state = ProductCollection.State.PUBLISHED,
                ),
                ProductCollection(
                    token = prepackEvent2.token.id,
                    name = "Updated Prepack 2",
                    state = ProductCollection.State.PUBLISHED,
                ),
            ),
        )
        val response = catalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer.InternalBulkUpdatePrepacks(request)

        val updatedEvents = eventBus.takeEvents<ProductCollectionEvent>()
        assertThat(updatedEvents).hasSize(2)

        val updatedEvent1 = updatedEvents.single { it.token == prepackEvent1.token }
        with(updatedEvent1) {
            assertThat(extraDataForCatalogSync!!.name).isEqualTo("Updated Prepack 1")
            assertThat(state).isEqualTo(ProductCollection.State.PUBLISHED)
        }

        val updatedEvent2 = updatedEvents.single { it.token == prepackEvent2.token }
        with(updatedEvent2) {
            assertThat(extraDataForCatalogSync!!.name).isEqualTo("Updated Prepack 2")
            assertThat(state).isEqualTo(ProductCollection.State.PUBLISHED)
        }

        // Verify response contains both updated prepacks
        assertThat(response.prepacks).hasSize(2)
        val responsePrepack1 = response.prepacks.single { it.token == prepackEvent1.token.id }
        assertThat(responsePrepack1.name).isEqualTo("Updated Prepack 1")
        assertThat(responsePrepack1.state).isEqualTo(ProductCollection.State.PUBLISHED)

        val responsePrepack2 = response.prepacks.single { it.token == prepackEvent2.token.id }
        assertThat(responsePrepack2.name).isEqualTo("Updated Prepack 2")
        assertThat(responsePrepack2.state).isEqualTo(ProductCollection.State.PUBLISHED)
    }

    @Test
    fun `partial update only changes specified fields`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = replicationBasedProductBuilder.build(brandToken)

        val prepackEvent = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            name = "Original Name",
            description = "Original Description",
            state = ProductCollection.State.DRAFT,
            bundle = ProductCollection.CollectionBundle.STORE_TYPE,
            hasPreorders = false,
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

        // Only update the name, leave other fields unchanged
        val request = InternalBulkUpdatePrepacksRequest(
            prepacks = listOf(
                ProductCollection(
                    token = prepackEvent.token.id,
                    name = "Updated Name Only",
                ),
            ),
        )
        catalogsRPCServiceInternalBulkUpdatePrepacksBlockingServer.InternalBulkUpdatePrepacks(request)

        val updatedEvent = eventBus.takeEvents<ProductCollectionEvent>().single()
        with(updatedEvent) {
            assertThat(token).isEqualTo(prepackEvent.token)
            assertThat(extraDataForCatalogSync!!.name).isEqualTo("Updated Name Only")
            assertThat(description).isEqualTo("Original Description") // Unchanged
            assertThat(state).isEqualTo(ProductCollection.State.DRAFT) // Unchanged
            assertThat(extraDataForCatalogSync!!.bundle).isEqualTo(ProductCollection.CollectionBundle.STORE_TYPE) // Unchanged
            assertThat(extraDataForCatalogSync!!.hasPreorders).isFalse() // Unchanged
        }
    }
}
