package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.proto.data.Brand
import com.faire.proto.data.ProductBasedCollectionOrderingRequest
import com.faire.proto.data.ProductBasedCollectionOrderingRequest.ProductBasedCollectionOrdering
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest
import com.faire.proto.data.UpdateProductBasedCollectionItemOrderingRequest.ProductBasedCollectionItemOrdering
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class RealRetailerProductBasedCollectionReadServiceTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var retailerProductBasedCollectionReadService: RetailerProductBasedCollectionReadService

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester

    @Before
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
    }

    @Test
    fun `can get highest ranked product based collection for product`() {
        val productsInFirstCollection = List(3) { productBuilderProvider.get().build(brand) }
        val productToRequest = productsInFirstCollection.first()
        val productsInSecondCollection = List(2) { productBuilderProvider.get().build(brand) } + productToRequest
        repeat(2) { productBuilderProvider.get().build(brand).token!! }

        val firstCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = productsInFirstCollection,
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Goat milk soaps",
            ),
        )
        // to make sure they will respect the creation order
        clock.advance(1, TimeUnit.MINUTES)

        val secondCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = productsInSecondCollection,
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Olive oil soaps",
            ),
        )

        brandUser.updateOrdering(
            orderingRequest = ProductBasedCollectionOrderingRequest(
                state = PUBLISHED,
                orderingsByToken = mapOf(
                    firstCollection.token!! to ProductBasedCollectionOrdering(
                        oldIndex = 0,
                        newIndex = 1,
                    ),
                    secondCollection.token!! to ProductBasedCollectionOrdering(
                        oldIndex = 1,
                        newIndex = 0,
                    ),
                ),
            ),
        )

        val retailer = retailerUserTesterFactory.signUp()
        val leanProductBasedCollectionData = retailer.withDefaultScopes {
            retailerProductBasedCollectionReadService.getFirstPublishedLeanProductBasedCollectionForProduct(
                productToken = productToRequest.token!!.toToken(),
                maxProducts = 20,
            )
        }

        assertThat(leanProductBasedCollectionData!!.token.id).isEqualTo(secondCollection.token)
        assertThat(leanProductBasedCollectionData.name).isEqualTo(secondCollection.name)
        assertThat(
            leanProductBasedCollectionData.unfilteredProductTokens,
        ).containsExactlyInAnyOrderElementsOf(productsInSecondCollection.map { it.token!!.toToken() })
    }

    @Test
    fun `returns null when there is no collection containing the product`() {
        val productToken = productBuilderProvider.get().build(brand).token!!.toToken<PRODUCT>()
        val retailer = retailerUserTesterFactory.signUp()

        val leanProductBasedCollectionData = retailer.withDefaultScopes {
            retailerProductBasedCollectionReadService.getFirstPublishedLeanProductBasedCollectionForProduct(productToken, 20)
        }
        assertThat(leanProductBasedCollectionData).isNull()
    }

    @Test
    fun `can limit the number of products returned`() {
        val productsInCollection = List(6) { productBuilderProvider.get().build(brand) }
        val productToRequest = productsInCollection.first()

        val collection = brandUser.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                products = productsInCollection,
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Goat milk soaps",
            ),
        )
        val oldOrderingsByToken = collection.items.mapIndexed { index, item -> item.token!! to index }.toMap()

        val orderingsByToken = collection.items.reversed().mapIndexed { index, item ->
            item.token!! to index
        }.toMap()

        brandUser.updateBrandProductBasedCollectionItemsOrdering(
            productBasedCollectionToken = collection.token!!.toToken(),
            orderingRequest = UpdateProductBasedCollectionItemOrderingRequest(
                orderingsByToken = orderingsByToken.mapValues { (token, newOrder) ->
                    ProductBasedCollectionItemOrdering(
                        oldIndex = oldOrderingsByToken.getValue(token),
                        newIndex = newOrder,
                    )
                },
            ),
        )

        val retailer = retailerUserTesterFactory.signUp()

        val leanProductBasedCollectionData = retailer.withDefaultScopes {
            retailerProductBasedCollectionReadService.getFirstPublishedLeanProductBasedCollectionForProduct(
                productToken = productToRequest.token!!.toToken(),
                maxProducts = 2,
            )
        }

        val productsInCollectionOrder = productsInCollection.reversed()
        assertThat(leanProductBasedCollectionData?.unfilteredProductTokens).containsExactly(
            productsInCollectionOrder[0].token!!.toToken(),
            productsInCollectionOrder[1].token!!.toToken(),
        )
    }

    @Test
    fun `can fetch lean product based collection by token`() {
        val productsInCollection = List(3) { productBuilderProvider.get().build(brand) }
        val collection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = productsInCollection,
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Goat milk soaps",
            ),
        )

        val retailer = retailerUserTesterFactory.signUp()

        val leanProductBasedCollection = retailer.withDefaultScopes {
            retailerProductBasedCollectionReadService.getPublishedLeanProductBasedCollection(collection.token!!.toToken(), 10)
        }
        with(leanProductBasedCollection!!) {
            assertThat(token.id).isEqualTo(collection.token)
            assertThat(name).isEqualTo(collection.name)
            assertThat(unfilteredProductTokens).containsExactlyElementsOf(productsInCollection.map { it.token!!.toToken() })
        }
    }

    @Test
    fun `returns null when no product based collection exists with the given token`() {
        val retailer = retailerUserTesterFactory.signUp()
        val nonExistentToken = Token.generate<PRODUCT_BASED_COLLECTION>()

        assertThat(
            retailer.withDefaultScopes {
                retailerProductBasedCollectionReadService.getPublishedLeanProductBasedCollection(nonExistentToken, 10)
            },
        ).isNull()
    }
}
