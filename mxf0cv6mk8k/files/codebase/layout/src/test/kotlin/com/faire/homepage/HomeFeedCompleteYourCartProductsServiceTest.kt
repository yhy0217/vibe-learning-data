package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.env.FakeEnv
import com.faire.core.executors.FaireExecutors
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchRecommendedProductsRequest.ProductRecommendationSurface.HOME_FEED_MORE_FROM_BRAND
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingBrandCart
import com.faire.proto.inference.streaming.StreamingBrandCartData
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProductData
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.rfc3339.Timestamp
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.google.common.util.concurrent.MoreExecutors
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val TEST_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_SURFACE_CONTAINER_UNKNOWN,
    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
)

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedCompleteYourCartProductsServiceTest {

    private val retailerToken = Token.generate<RETAILER>()
    private val activeCartToken = "c_active_cart"
    private val requestId = "request_123"
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val streamingFeatureStore = mockk<StreamingFeatureStore>()
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient>()
    private val faireExecutors = mockk<FaireExecutors> {
        every { newDirectExecutorService(any()) } returns MoreExecutors.newDirectExecutorService()
    }
    private val service = HomeFeedCompleteYourCartProductsService(
        streamingFeatureStore = streamingFeatureStore,
        layoutEntitiesProvider = layoutEntitiesProvider,
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        faireExecutors = faireExecutors,
        env = FakeEnv(),
    )

    @BeforeEach
    fun setUp() {
        every {
            layoutEntitiesProvider.getLayoutRetailer(retailerToken)
        } returns LayoutRetailer(activeCartToken = activeCartToken)
    }

    @Test
    fun `returns an empty map when there is no active cart`() {
        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns null
        assertThat(service.getTargetBrandCartedProductsForRetailer(retailerToken)).isEmpty()

        every { layoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns LayoutRetailer(activeCartToken = null)
        assertThat(service.getTargetBrandCartedProductsForRetailer(retailerToken)).isEmpty()
    }

    @Test
    fun `returns an empty map when no target brands are resolved from the streaming feature store`() {
        stubBrandCarts(brandCartData = null)

        assertThat(service.getTargetBrandCartedProductsForRetailer(retailerToken)).isEmpty()
    }

    @Test
    fun `returns an empty map when no brand carts match the active cart token`() {
        stubBrandCarts(
            StreamingBrandCartData(
                streamingBrandCarts = listOf(activeBrandCart("c_other_cart", Token.generate<BRAND>())),
            ),
        )

        assertThat(service.getTargetBrandCartedProductsForRetailer(retailerToken)).isEmpty()
    }

    @Test
    fun `returns an empty map when brand carts are not active with a positive quantity item`() {
        stubBrandCarts(
            StreamingBrandCartData(
                streamingBrandCarts = listOf(
                    activeBrandCart(activeCartToken, Token.generate<BRAND>(), activeInCartWithPositiveQuantityItem = false),
                ),
            ),
        )

        assertThat(service.getTargetBrandCartedProductsForRetailer(retailerToken)).isEmpty()
    }

    @Test
    fun `dedupes brand carts by brand, keeping only the highest version`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        stubBrandCarts(
            StreamingBrandCartData(
                streamingBrandCarts = listOf(
                    activeBrandCart(activeCartToken, brandToken, brandCartVersion = 1L, activeInCartWithPositiveQuantityItem = false),
                    activeBrandCart(activeCartToken, brandToken, brandCartVersion = 2L, activeInCartWithPositiveQuantityItem = true),
                ),
            ),
        )
        stubCartedProducts(listOf(cartedProduct(brandToken, productToken)))

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result).containsExactly(entry(brandToken, listOf(productToken)))
    }

    @Test
    fun `returns fewer than 4 target brands when fewer than 4 are eligible`() {
        val brandTokens = (1..2).map { Token.generate<BRAND>() }
        stubBrandCarts(StreamingBrandCartData(streamingBrandCarts = brandTokens.map { activeBrandCart(activeCartToken, it) }))
        stubCartedProducts(brandTokens.map { cartedProduct(it, Token.generate<PRODUCT>()) })

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result.keys).containsExactlyInAnyOrderElementsOf(brandTokens)
    }

    @Test
    fun `drops target brands with no carted products`() {
        val brandWithProducts = Token.generate<BRAND>()
        val brandWithoutProducts = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        stubBrandCarts(
            StreamingBrandCartData(
                streamingBrandCarts = listOf(
                    activeBrandCart(activeCartToken, brandWithProducts),
                    activeBrandCart(activeCartToken, brandWithoutProducts),
                ),
            ),
        )
        stubCartedProducts(listOf(cartedProduct(brandWithProducts, productToken)))

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result).containsExactly(entry(brandWithProducts, listOf(productToken)))
    }

    @Test
    fun `prefers brands with carted products so it can still return NUM_TARGET_BRANDS`() {
        val brandsWithProducts = (1..4).map { Token.generate<BRAND>() }
        val brandWithoutProducts = Token.generate<BRAND>()
        val allBrands = brandsWithProducts + brandWithoutProducts
        stubBrandCarts(StreamingBrandCartData(streamingBrandCarts = allBrands.map { activeBrandCart(activeCartToken, it) }))
        stubCartedProducts(brandsWithProducts.map { cartedProduct(it, Token.generate<PRODUCT>()) })

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result.keys).containsExactlyInAnyOrderElementsOf(brandsWithProducts)
    }

    @Test
    fun `randomly selects 4 target brands from only the 20 most recently active brand carts`() {
        val brandTokens = (1..22).map { Token.generate<BRAND>() }
        stubBrandCarts(
            StreamingBrandCartData(
                streamingBrandCarts = brandTokens.mapIndexed { index, brandToken ->
                    activeBrandCart(activeCartToken, brandToken, lastItemAddedAtSeconds = index.toLong())
                },
            ),
        )
        stubCartedProducts(brandTokens.map { cartedProduct(it, Token.generate<PRODUCT>()) })
        val oldestExcludedBrandTokens = brandTokens.take(2)

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result.keys).hasSize(4)
        assertThat(result.keys).doesNotContainAnyElementsOf(oldestExcludedBrandTokens)
    }

    @Test
    fun `maps the resolved target brand to its carted product tokens from the streaming feature store`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        stubBrandCarts(StreamingBrandCartData(streamingBrandCarts = listOf(activeBrandCart(activeCartToken, brandToken))))
        stubCartedProducts(listOf(cartedProduct(brandToken, productToken)))

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result).containsExactly(entry(brandToken, listOf(productToken)))
    }

    @Test
    fun `dedupes duplicate carted product tokens within a brand`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        stubBrandCarts(StreamingBrandCartData(streamingBrandCarts = listOf(activeBrandCart(activeCartToken, brandToken))))
        stubCartedProducts(
            listOf(
                cartedProduct(brandToken, productToken),
                cartedProduct(brandToken, productToken),
            ),
        )

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result).containsExactly(entry(brandToken, listOf(productToken)))
    }

    @Test
    fun `excludes checked-out, removed, and unknown-quantity carted products`() {
        val brandToken = Token.generate<BRAND>()
        val inCartProduct = Token.generate<PRODUCT>()
        stubBrandCarts(StreamingBrandCartData(streamingBrandCarts = listOf(activeBrandCart(activeCartToken, brandToken))))
        stubCartedProducts(
            listOf(
                cartedProduct(brandToken, inCartProduct),
                cartedProduct(brandToken, Token.generate<PRODUCT>(), isCheckedOut = true),
                cartedProduct(brandToken, Token.generate<PRODUCT>(), quantity = 0L),
                cartedProduct(brandToken, Token.generate<PRODUCT>(), quantity = null),
            ),
        )

        val result = service.getTargetBrandCartedProductsForRetailer(retailerToken)

        assertThat(result).containsExactly(entry(brandToken, listOf(inCartProduct)))
    }

    @Test
    fun `returns an empty map of more-from-brand products when there are no target brands`() {
        val result = getMoreFromBrandProducts(targetBrandCartedProducts = mapOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `fans out a getMoreFromBrandProducts request per target brand`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val cartedProductA = Token.generate<PRODUCT>()
        val cartedProductB = Token.generate<PRODUCT>()
        val recommendedProductA = RpcProduct(token = Token.generate<PRODUCT>().id)
        val recommendedProductB = RpcProduct(token = Token.generate<PRODUCT>().id)
        stubRecommendation(brandA, cartedProductA, recommendedProductA)
        stubRecommendation(brandB, cartedProductB, recommendedProductB)

        val result = getMoreFromBrandProducts(
            targetBrandCartedProducts = mapOf(brandA to listOf(cartedProductA), brandB to listOf(cartedProductB)),
        )

        assertThat(result).containsExactlyInAnyOrderEntriesOf(
            mapOf(brandA to listOf(recommendedProductA), brandB to listOf(recommendedProductB)),
        )
    }

    @Test
    fun `drops only the brands whose more-from-brand fetch throws`() {
        val brandA = Token.generate<BRAND>()
        val brandB = Token.generate<BRAND>()
        val cartedProductA = Token.generate<PRODUCT>()
        val cartedProductB = Token.generate<PRODUCT>()
        val recommendedProductB = RpcProduct(token = Token.generate<PRODUCT>().id)
        every {
            searchRecommendedProductsClient.getMoreFromBrandProducts(
                retailerToken = retailerToken.id,
                brandToken = brandA.id,
                anchorProductTokens = listOf(cartedProductA.id),
                requestId = requestId,
                maxNumResults = any(),
                surface = HOME_FEED_MORE_FROM_BRAND,
                productContainerDefinition = TEST_CONTAINER_DEFINITION,
            )
        } throws RuntimeException("search unavailable")
        stubRecommendation(brandB, cartedProductB, recommendedProductB)

        val result = getMoreFromBrandProducts(
            targetBrandCartedProducts = mapOf(brandA to listOf(cartedProductA), brandB to listOf(cartedProductB)),
        )

        assertThat(result).containsExactly(entry(brandB, listOf(recommendedProductB)))
    }

    @Test
    fun `asks for more products per brand than a full tile needs`() {
        val brandToken = Token.generate<BRAND>()
        val cartedProductToken = Token.generate<PRODUCT>()
        val recommendedProduct = RpcProduct(token = Token.generate<PRODUCT>().id)
        // A tile renders 4 product images and the producer drops products that fail tile resolution, so the
        // fetch has to come back with more than 4 candidates for those drops to be absorbed.
        every {
            searchRecommendedProductsClient.getMoreFromBrandProducts(
                retailerToken = retailerToken.id,
                brandToken = brandToken.id,
                anchorProductTokens = listOf(cartedProductToken.id),
                requestId = requestId,
                maxNumResults = 10,
                surface = HOME_FEED_MORE_FROM_BRAND,
                productContainerDefinition = TEST_CONTAINER_DEFINITION,
            )
        } returns ProductRecommendationResponse(requestId = requestId, rpcProducts = listOf(recommendedProduct))

        val result = getMoreFromBrandProducts(
            targetBrandCartedProducts = mapOf(brandToken to listOf(cartedProductToken)),
        )

        assertThat(result).containsExactly(entry(brandToken, listOf(recommendedProduct)))
    }

    private fun getMoreFromBrandProducts(
        targetBrandCartedProducts: Map<Token<BRAND>, List<Token<PRODUCT>>>,
    ): Map<Token<BRAND>, List<RpcProduct>> {
        return service.getMoreFromBrandProductsForRetailer(
            retailerToken = retailerToken,
            requestId = requestId,
            targetBrandCartedProducts = targetBrandCartedProducts,
            productContainerDefinition = TEST_CONTAINER_DEFINITION,
        )
    }

    private fun stubRecommendation(
        brandToken: Token<BRAND>,
        cartedProductToken: Token<PRODUCT>,
        recommendedProduct: RpcProduct,
    ) {
        every {
            searchRecommendedProductsClient.getMoreFromBrandProducts(
                retailerToken = retailerToken.id,
                brandToken = brandToken.id,
                anchorProductTokens = listOf(cartedProductToken.id),
                requestId = requestId,
                maxNumResults = any(),
                surface = HOME_FEED_MORE_FROM_BRAND,
                productContainerDefinition = TEST_CONTAINER_DEFINITION,
            )
        } returns ProductRecommendationResponse(
            requestId = requestId,
            rpcProducts = listOf(recommendedProduct),
        )
    }

    private fun stubBrandCarts(brandCartData: StreamingBrandCartData?) {
        every {
            streamingFeatureStore.getNonFeature(
                nonFeatureType = NonFeatureTypes.BrandsInCarts,
                identifier = retailerToken.id,
            )
        } returns brandCartData
    }

    private fun stubCartedProducts(cartedProducts: List<StreamingCartedProduct>) {
        every {
            streamingFeatureStore.getNonFeature(
                nonFeatureType = NonFeatureTypes.CartedProducts,
                identifier = retailerToken.id,
            )
        } returns StreamingCartedProductData(cartedProducts = cartedProducts)
    }

    private fun activeBrandCart(
        cartToken: String,
        brandToken: Token<BRAND>,
        brandCartVersion: Long = 1L,
        activeInCartWithPositiveQuantityItem: Boolean = true,
        lastItemAddedAtSeconds: Long = 0L,
    ): StreamingBrandCart {
        return StreamingBrandCart(
            brandCartForStreamingBrandCart = StreamingBrandCart.BrandCartForStreamingBrandCart(
                brandToken = brandToken.id,
                cartToken = cartToken,
                brandCartVersion = brandCartVersion,
                activeInCartWithPositiveQuantityItem = activeInCartWithPositiveQuantityItem,
                lastItemAddedAt = Timestamp(seconds = lastItemAddedAtSeconds),
            ),
            timestamp = null,
        )
    }

    private fun cartedProduct(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        isCheckedOut: Boolean = false,
        quantity: Long? = 1L,
    ): StreamingCartedProduct {
        return StreamingCartedProduct(
            product = ProductForStreamingCartedProduct(
                productToken = productToken.id,
                brandToken = brandToken.id,
                isCheckedOut = isCheckedOut,
                quantity = quantity,
            ),
            timestamp = null,
        )
    }
}
