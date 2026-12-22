package com.faire.product.arrangement

import com.faire.brand.shop_preferences.updateShopPreferences
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.arrangement.test_rule.MarketplaceArrangementIntegrationTestModule
import com.faire.product.buildReplicated
import com.faire.product.marketplaceArrangement
import com.faire.product.rearrangeProducts
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RearrangeProductsRequest
import com.faire.proto.data.ShopPreferences
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.maker_products.MakerProductsRetriever
import com.faire.test.BrandBuilder
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS)
@MiskTest(startService = true)
internal class MarketplaceArrangementTest {
    @MiskTestModule
    private val module = MarketplaceArrangementIntegrationTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var makerProductsRetriever: MakerProductsRetriever

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var productWithSingleOption: Product
    private lateinit var productWithMultipleOptions: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)

        productWithMultipleOptions = productBuilderProvider.get()
            .setName("Test Product 2")
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("Size", "S")),
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                            wholesalePrice = moneyOf(10L, CurrencyUnit.USD.code),
                            retailPrice = moneyOf(20L, CurrencyUnit.USD.code),
                        ),
                    ),
                    brandCode = "sku-01",
                ),
                ProductOption(
                    variations = listOf(ProductVariation("Size", "L")),
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                            wholesalePrice = moneyOf(20L, CurrencyUnit.USD.code),
                            retailPrice = moneyOf(40L, CurrencyUnit.USD.code),
                        ),
                    ),
                    brandCode = "sku-02",
                ),
            )
            .build(brand)

        productWithSingleOption = productBuilderProvider.get()
            .setName("Test Product 1")
            .setAvailableUnits(10)
            .setBrandCode("sku-01")
            .setImages(listOf(Image(url = "https://faire.com/product1", type = Image.Type.HERO)))
            .setPricesByWholesale(10L)
            .build(brand)
    }

    @Test
    fun `no products returns empty list`() {
        val brandTokenWithNoProducts = brandBuilderProvider.get().build().token!!
        val brandUserWithNoProducts = brandUserTesterFactory.signUp(brandTokenWithNoProducts)

        val response = brandUserWithNoProducts.marketplaceArrangement(brandTokenWithNoProducts.toToken())
        assertThat(response.products).isEmpty()
        assertThat(response.paginationData!!.totalResults).isEqualTo(0)
    }

    @Test
    fun `when search query matches no products in custom sort returns empty list`() {
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        val response = brandUser.marketplaceArrangement(
            brandToken = brand.token!!.toToken(),
            query = "THIS WONT MATCH ANYTHING",
        )
        assertThat(response.products).isEmpty()
        assertThat(response.paginationData!!.totalResults).isEqualTo(0)
    }

    @Test
    fun `pagination returns correct page information`() {
        (3..21).map { index ->
            productBuilderProvider.get()
                .setName("Test Product $index")
                .build(brand)
        }

        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        val response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        // including the two products initialized in setup()
        assertThat(response.products).hasSize(20)
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20)
            assertThat(pageCount).isEqualTo(2)
            assertThat(totalResults).isEqualTo(21)
        }
    }

    @Test
    fun `ensure fetchCutoffProductScore can be queried`() {
        transactor.callReplicaReadOnly { session ->
            val result = makerProductsRetriever.fetchCutoffProductScore(
                session = session,
                brandToken = brand.token!!.toToken(),
                includeBackordered = false,
                includeSalesPaused = false,
                includeInactive = false,
                offset = 0,
            )
            assertThat(result).isNotNull()
        }
    }

    @Test
    fun `faire arrangement returns correct product info`() {
        searchServiceClient.overrideProductsByBrand(
            brand = brand.token!!.toToken(),
            productTokens = listOf(productWithSingleOption.token!!.toToken(), productWithMultipleOptions.token!!.toToken()),
        )

        val response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products).hasSize(2)
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(2)
        }
        with(response.products.first()) {
            assertThat(token).isEqualTo(productWithSingleOption.token)
            assertThat(name).isEqualTo("Test Product 1")
            assertThat(skuOrMultiple).isEqualTo("sku-01")
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
            assertThat(image?.url).isEqualTo("https://faire.com/product1")
            assertThat(createdAt).isEqualTo(productWithSingleOption.createdAt)
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(10L)
            assertThat(hasMultiplePrices).isFalse()
        }
        with(response.products.last()) {
            assertThat(token).isEqualTo(productWithMultipleOptions.token)
            assertThat(name).isEqualTo("Test Product 2")
            assertThat(skuOrMultiple).isEqualTo("Multiple")
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
            assertThat(createdAt).isEqualTo(productWithMultipleOptions.createdAt)
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(10L)
            assertThat(hasMultiplePrices).isTrue()
        }
    }

    @Test
    fun `custom arrangement returns correct product info`() {
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        val response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products).hasSize(2)
        with(response.paginationData!!) {
            assertThat(pageNumber).isEqualTo(1)
            assertThat(pageSize).isEqualTo(20)
            assertThat(pageCount).isEqualTo(1)
            assertThat(totalResults).isEqualTo(2)
        }
        with(response.products.first()) {
            assertThat(token).isEqualTo(productWithSingleOption.token)
            assertThat(name).isEqualTo("Test Product 1")
            assertThat(skuOrMultiple).isEqualTo("sku-01")
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
            assertThat(image?.url).isEqualTo("https://faire.com/product1")
            assertThat(createdAt).isEqualTo(productWithSingleOption.createdAt)
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(10L)
            assertThat(hasMultiplePrices).isFalse()
        }
        with(response.products.last()) {
            assertThat(token).isEqualTo(productWithMultipleOptions.token)
            assertThat(name).isEqualTo("Test Product 2")
            assertThat(skuOrMultiple).isEqualTo("Multiple")
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
            assertThat(createdAt).isEqualTo(productWithMultipleOptions.createdAt)
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(10L)
            assertThat(hasMultiplePrices).isTrue()
        }
    }

    @Test
    fun `marketplace arrangement can search with query`() {
        // Faire arrangement uses RPC which only supports manually overriding products in tests
        // so we are only testing custom arrangement here and assume that query brand products is
        // well tested in search service
        productBuilderProvider.get()
            .setName("Another Product")
            .setAvailableUnits(10)
            .setPricesByWholesale(30L)
            .build(brand)

        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        var response = brandUser.marketplaceArrangement(brand.token!!.toToken(), query = "Test Product")
        assertThat(response.products).hasSize(2)
        assertThat(response.products.map { it.name }).containsExactlyInAnyOrder("Test Product 1", "Test Product 2")

        response = brandUser.marketplaceArrangement(brand.token!!.toToken(), query = "Another")
        assertThat(response.products).hasSize(1)
        assertThat(response.products.map { it.name }).containsExactlyInAnyOrder("Another Product")

        response = brandUser.marketplaceArrangement(brand.token!!.toToken(), query = "Product")
        assertThat(response.products).hasSize(3)
        assertThat(response.products.map { it.name })
            .containsExactlyInAnyOrder("Test Product 1", "Test Product 2", "Another Product")
    }

    @Test
    fun `prepack does not have influence on the result`() {
        prePackProductBuilderProvider.get()
            .fromProduct(productWithMultipleOptions)
            .setSizeVariations(
                mapOf(
                    "S" to 2,
                    "L" to 2,
                ),
            )
            .setPackName("Pack A")
            .buildReplicated(brand.token!!.toToken(), serviceEventFixture)
            .second

        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        val response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products).hasSize(2)
        with(response.products.last()) {
            assertThat(token).isEqualTo(productWithMultipleOptions.token)
            assertThat(name).isEqualTo("Test Product 2")
            assertThat(skuOrMultiple).isEqualTo("Multiple")
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
            assertThat(createdAt).isEqualTo(productWithMultipleOptions.createdAt)
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(10L)
            assertThat(hasMultiplePrices).isTrue()
        }
    }

    @Test
    fun `endpoint returns correct result while user switching between faire and custom arrangement setting`() {
        // Make a few more products
        val newProductTokens = (3..10).map { index ->
            productBuilderProvider.get()
                .setName("Test Product $index")
                .build(brand).token!!
        }

        searchServiceClient.overrideProductsByBrand(
            brand = brand.token!!.toToken(),
            productTokens = listOf<Token<PRODUCT>>(
                productWithSingleOption.token!!.toToken(),
                productWithMultipleOptions.token!!.toToken(),
            ) + newProductTokens.map { it.toToken() },
        )

        // User starts with Faire arrangement
        var response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).containsExactlyElementsOf(
            listOf(productWithSingleOption.token, productWithMultipleOptions.token) + newProductTokens,
        )

        // User switches to custom arrangement
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).containsExactlyElementsOf(
            newProductTokens.reversed() + listOf(productWithSingleOption.token, productWithMultipleOptions.token),
        )

        // User makes some custom arrangements
        brandUser.rearrangeProducts(
            RearrangeProductsRequest(
                productTokens = newProductTokens + listOf(
                    productWithMultipleOptions.token!!,
                    productWithSingleOption.token!!,
                ),
            ),
        )

        // Make sure the custom arrangement is reflected in the response
        response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).containsExactlyElementsOf(
            newProductTokens + listOf(productWithMultipleOptions.token, productWithSingleOption.token),
        )

        // Go back to Faire arrangement and check the order is not changed
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = false))

        response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).containsExactlyElementsOf(
            listOf(productWithSingleOption.token, productWithMultipleOptions.token) + newProductTokens,
        )

        // Go back to custom arrangement and check the custom order is saved
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))

        response = brandUser.marketplaceArrangement(brand.token!!.toToken())
        assertThat(response.products.map { it.token }).containsExactlyElementsOf(
            newProductTokens + listOf(productWithMultipleOptions.token, productWithSingleOption.token),
        )
    }
}
