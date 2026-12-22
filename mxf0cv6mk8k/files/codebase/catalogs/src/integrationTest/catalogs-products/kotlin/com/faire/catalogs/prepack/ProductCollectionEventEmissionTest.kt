package com.faire.catalogs.prepack

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.createOrUpdatePrepack
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FAIRE_IMAGE_CDN_URL
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Image
import com.faire.proto.data.Image.Type.HERO
import com.faire.proto.data.ProductCollection
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductCollectionEventEmissionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)

        eventBus.clearAllEvents()
    }

    @Test
    fun `creating and updating a prepack emits an event`() {
        val prepackResult = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Tasseled Cardigan Pack A")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName("Tasseled Cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        val collection = prepackResult.second

        val prepackToken = collection.token!!.toToken<PREPACK>()

        val createEvents = eventBus.takeEvents<ProductCollectionEvent>()
        assertThat(createEvents)
            .singleElement()
            .satisfies { ev ->
                assertThat(ev.token).isEqualTo(prepackToken)
                assertThat(ev.brandToken).isEqualTo(collection.brandToken!!.toToken<BRAND>())
                assertThat(ev.prepackItems).hasSize(collection.items.size)
                assertThat(ev.prepackItems)
                    .extracting<Token<PREPACK_ITEM>>(ProductCollectionEvent.Item::token)
                    .containsExactlyInAnyOrderElementsOf(collection.items.mapToSet { it.token!!.toToken() })
                assertThat(ev.createdAt).isNotNull()
                assertThat(ev.updatedAt).isNotNull()
            }

        // Inactive prepacks can be returned based on parameter on GET endpoint but are always returned by POST endpoint
        brandUser.createOrUpdatePrepack(
            collection.copy(state = ProductCollection.State.DRAFT),
        )
        assertThat(eventBus.takeEvents<ProductCollectionEvent>())
            .singleElement()
            .satisfies { ev ->
                assertThat(ev.token).isEqualTo(prepackToken)
                assertThat(ev.state).isEqualTo(ProductCollection.State.DRAFT)
                assertThat(ev.createdAt).isEqualTo(createEvents.single().createdAt)
                assertThat(ev.updatedAt).isNotNull()
            }
    }

    @Test
    fun `creating and updating a prepack items emits an event`() {
        val prepackResult = prePackProductBuilderProvider.get()
            .withProduct {
                setName("Tasseled Cardigan Pack A")
                setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                setImages(
                    listOf(
                        Image(
                            width = 9,
                            height = 9,
                            url = "$FAIRE_IMAGE_CDN_URL/prepack-image.jpg",
                            type = HERO,
                        ),
                    ),
                )
            }
            .setPackName("Tasseled Cardigan Pack A")
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)
        val collection = prepackResult.second

        eventBus.clearAllEvents()

        val prepackToken = collection.token!!.toToken<PREPACK>()

        // Inactive prepacks can be returned based on parameter on GET endpoint but are always returned by POST endpoint
        val firstItem = collection.items.first()
        brandUser.createOrUpdatePrepack(
            collection.copy(items = collection.items.drop(1) + firstItem.copy(quantity = firstItem.quantity!! * 2)),
        )
        assertThat(eventBus.takeEvents<ProductCollectionEvent>())
            .singleElement()
            .satisfies { ev ->
                assertThat(ev.token).isEqualTo(prepackToken)
                assertThat(ev.prepackItems.single { it.token == firstItem.token!!.toToken<PREPACK_ITEM>() }.quantity)
                    .isEqualTo(firstItem.quantity!! * 2)
            }
    }
}
