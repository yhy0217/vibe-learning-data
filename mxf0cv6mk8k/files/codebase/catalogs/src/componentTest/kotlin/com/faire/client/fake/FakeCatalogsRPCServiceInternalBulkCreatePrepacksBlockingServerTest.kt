package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.proto.InternalBulkCreatePrepacksRequest
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollectionItem
import com.faire.proto.data.ProductVariation
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var catalogsRPCServiceInternalBulkCreatePrepacksBlockingServer:
        FakeCatalogsRPCServiceInternalBulkCreatePrepacksBlockingServer

    @Inject
    private lateinit var replicationBasedProductBuilder: ReplicationBasedProductBuilder

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `bulk create prepacks emits event`() {
        val brandTokenVal = Token.generate<BRAND>()
        val product = replicationBasedProductBuilder
            .withVariations(
                listOf(
                    ProductVariation("size", "S"),
                    ProductVariation("size", "M"),
                    ProductVariation("size", "L"),
                ),
            ).build(brandTokenVal)

        val smallOption = product.options.single { opt -> opt.variations.any { it.value_ == "S" } }
        val mediumOption = product.options.single { opt -> opt.variations.any { it.value_ == "M" } }
        val largeOption = product.options.single { opt -> opt.variations.any { it.value_ == "L" } }

        eventBus.clearEvents<ProductCollectionEvent>()

        val request = InternalBulkCreatePrepacksRequest(
            prepacks = listOf(
                ProductCollection(
                    brandToken = brandTokenVal.id,
                    name = "My prepack",
                    description = "A brand new prepack",
                    collectionBundle = ProductCollection.CollectionBundle.STORE_TYPE,
                    state = ProductCollection.State.PUBLISHED,
                    items = listOf(
                        ProductCollectionItem(
                            productToken = product.token,
                            productOptionToken = smallOption.token,
                            quantity = 1,
                            ordering = 1,
                        ),
                        ProductCollectionItem(
                            productToken = product.token,
                            productOptionToken = mediumOption.token,
                            quantity = 2,
                            ordering = 2,
                        ),
                        ProductCollectionItem(
                            productToken = product.token,
                            productOptionToken = largeOption.token,
                            quantity = 1,
                            ordering = 3,
                        ),
                    ),
                ),
            ),
        )

        catalogsRPCServiceInternalBulkCreatePrepacksBlockingServer.InternalBulkCreatePrepacks(request)

        val published = eventBus.takeEvents<ProductCollectionEvent>().single()
        with(published) {
            assertThat(this.brandToken).isEqualTo(brandTokenVal)
            assertThat(state).isEqualTo(ProductCollection.State.PUBLISHED)
            assertThat(extraDataForCatalogSync!!.name).isEqualTo("My prepack")
            val items = extraDataForCatalogSync!!.items!!
            assertThat(items).hasSize(3)
            assertThat(items).allSatisfy { assertThat(it.productToken!!.id).isEqualTo(product.token) }
            val smallItem = items.single { it.productOptionToken == smallOption.token!!.toToken<PRODUCT_OPTION>() }
            assertThat(smallItem.quantity).isEqualTo(1)
            assertThat(smallItem.ordering).isEqualTo(1)
            val mediumItem = items.single { it.productOptionToken == mediumOption.token!!.toToken<PRODUCT_OPTION>() }
            assertThat(mediumItem.quantity).isEqualTo(2)
            assertThat(mediumItem.ordering).isEqualTo(2)
            val largeItem = items.single { it.productOptionToken == largeOption.token!!.toToken<PRODUCT_OPTION>() }
            assertThat(largeItem.quantity).isEqualTo(1)
            assertThat(largeItem.ordering).isEqualTo(3)
        }
    }

    @Test
    fun `description is added if missing`() {
        val brandTokenVal = Token.generate<BRAND>()
        val product = replicationBasedProductBuilder.build(brandTokenVal)
        val option = product.options.single()

        eventBus.clearEvents<ProductCollectionEvent>()

        val request = InternalBulkCreatePrepacksRequest(
            prepacks = listOf(
                ProductCollection(
                    brandToken = brandTokenVal.id,
                    name = "My prepack",
                    collectionBundle = ProductCollection.CollectionBundle.STORE_TYPE,
                    state = ProductCollection.State.PUBLISHED,
                    items = listOf(
                        ProductCollectionItem(
                            productToken = product.token,
                            productOptionToken = option.token,
                            quantity = 1,
                            ordering = 1,
                        ),
                    ),
                ),
            ),
        )

        catalogsRPCServiceInternalBulkCreatePrepacksBlockingServer.InternalBulkCreatePrepacks(request)

        val published = eventBus.takeEvents<ProductCollectionEvent>().single()
        with(published) {
            assertThat(this.brandToken).isEqualTo(brandTokenVal)
            assertThat(description).isNotNull()
        }
    }
}
