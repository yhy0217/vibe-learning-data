package com.faire.catalogs.products

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.search.CatalogsElasticsearchTestHelper
import com.faire.catalogs.products.search.TestCatalogsRealElasticsearchWithRealIndexerModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventories
import com.faire.catalogs.test.product.build
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.moneyOf
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.core.protos.isFakeProductOptionToken
import com.faire.core.time.TestClock
import com.faire.money.FakeConversionRateRetriever
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.blueOption
import com.faire.product.buildEuropePrice
import com.faire.product.buildUsaPrice
import com.faire.product.getDefaultOption
import com.faire.product.getOption
import com.faire.product.redOption
import com.faire.product.setTesterPrice
import com.faire.product.setTimeForPreorderDates
import com.faire.product_based_collections.createProductBasedCollection
import com.faire.products.inventory.InventoryAdjustment
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CreateBrandProductTagRequest
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.SearchEligibleProductsRequest.SortBy.A_TO_Z
import com.faire.proto.data.SearchEligibleProductsRequest.SortBy.RECENTLY_CREATED
import com.faire.proto.data.SearchEligibleProductsResponse
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.test.RunJobs
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.DAYS
import java.util.concurrent.TimeUnit.SECONDS

@Suppress("LargeClass") // This was migrated from backend as-is
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsBrandProductsApiSearchEligibleProductsTest {

    @MiskTestModule
    private val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        Modules.override(TestCatalogsAppModule).with(TestCatalogsRealElasticsearchWithRealIndexerModule),
    )

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var elasticsearchTestHelper: CatalogsElasticsearchTestHelper

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand = brand)
    }

    @Test
    fun `empty search`() {
        with(brandUser.searchEligibleProducts(query = "non-existing")) {
            assertThat(results).isEmpty()
            assertThat(paginationData!!.totalResults).isEqualTo(0)
        }
    }

    @Test
    fun `filters for options which only match SKU`() {
        val product = productBuilderProvider.get()
            .setName("White T-Shirt")
            .addProductOption(
                listOf(ProductVariation("Style", "Crew")),
                "WTSH-CR",
            )
            .addProductOption(
                listOf(ProductVariation("Style", "V-Neck")),
                "WTSH-VN",
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        // "White" matches the product name so all options are returned
        val nameSearchResults = brandUser.searchEligibleProducts(query = "White")
        assertThat(nameSearchResults.results.single().optionDetails).hasSize(2)

        // "CR" only matches one option's SKU
        val skuSearchResults = brandUser.searchEligibleProducts(query = "CR")
        assertThat(skuSearchResults.results.single().optionDetails.single().brandCode).isEqualTo("WTSH-CR")
    }

    @Test
    fun `filters for options which only match SKU, prefix match when enabled`() {
        val product = productBuilderProvider.get()
            .setName("White T-Shirt")
            .addProductOption(
                listOf(ProductVariation("Style", "Crew")),
                "WTSH-CR",
            )
            .addProductOption(
                listOf(ProductVariation("Style", "V-Neck")),
                "WTSH-VN",
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        // "White" matches the product name even when prefixMatchSkuOnly is true
        val nameSearchResponse = brandUser.searchEligibleProducts(query = "White", prefixMatchSkuOnly = true)
        assertThat(nameSearchResponse.results.single().optionDetails).hasSize(2)

        // "WTSH" matches both options' SKU by prefix
        val fullPrefixResponse = brandUser.searchEligibleProducts(query = "WTSH", prefixMatchSkuOnly = true)
        assertThat(fullPrefixResponse.results.single().optionDetails).hasSize(2)

        // "WTSH-C" matches one option's SKU
        val singlePrefixResponse = brandUser.searchEligibleProducts(query = "WTSH-C", prefixMatchSkuOnly = true)
        assertThat(singlePrefixResponse.results.single().optionDetails.single().brandCode).isEqualTo("WTSH-CR")

        // "CR" matches no SKUs by prefix and does not appear in the name
        val substringResponse = brandUser.searchEligibleProducts(query = "CR", prefixMatchSkuOnly = true)
        assertThat(substringResponse.results).isEmpty()
    }

    @Test
    fun `return all options when includeAllProductOptions is set even when some options don't match the query`() {
        val product = productBuilderProvider.get()
            .setName("White T-Shirt")
            .addProductOption(
                listOf(ProductVariation("Style", "Crew")),
                "WTSH-CR",
            )
            .addProductOption(
                listOf(ProductVariation("Style", "V-Neck")),
                "WTSH-VN",
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val skuSearchResults = brandUser.searchEligibleProducts(
            query = "CR",
            includeAllProductOptions = true,
        )
        assertThat(skuSearchResults.results.single().optionDetails).hasSize(2)
    }

    @Test
    fun `default option name is not sent`() {
        val product = productBuilderProvider.get()
            .setName("Black T-Shirt")
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val response = brandUser.searchEligibleProducts(query = "Black")
        assertThat(response.results.single().optionDetails.single().name).isEmpty()
    }

    @Test
    fun `option names use slashes`() {
        val product = productBuilderProvider.get()
            .setName("T-Shirt")
            .addProductOption(
                listOf(ProductVariation("Color", "Red"), ProductVariation("Size", "Medium")),
                "TSH-RED-M",
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val response = brandUser.searchEligibleProducts(query = "t-shirt")
        assertThat(response.results.single().optionDetails.single().name).isEqualTo("Red / Medium")
    }

    @Test
    fun `search results returns product details`() {
        val product = productBuilderProvider.get()
            .setName("T-Shirt")
            .setUnitMultiplier(5)
            .build(brand)

        val productWithTester = productBuilderProvider.get()
            .setName("Test this tester")
            .setTesterPrice(moneyOf(14_95L, CurrencyUnit.USD))
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product, productWithTester))

        with(brandUser.searchEligibleProducts(query = "t-shirt").results.single()) {
            assertThat(unitMultiplier).isEqualTo(5)
            assertThat(productToken).isEqualTo(product.token)

            val backorderedOptionDetails = optionDetails.single()
            assertThat(backorderedOptionDetails.hasTesters).isFalse()
            assertThat(backorderedOptionDetails.testerPrice).isNull()
        }

        with(brandUser.searchEligibleProducts(query = "tester").results.single()) {
            assertThat(productToken).isEqualTo(productWithTester.token)
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)

            val optionWithTesterDetails = optionDetails.single()
            assertThat(optionWithTesterDetails.hasTesters).isTrue()
            assertThat(optionWithTesterDetails.testerPrice).isEqualTo(moneyOf(14_95L, USD))
            assertThat(optionWithTesterDetails.brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
        }
    }

    @Test
    fun `search results enforce shop currency for wholesale prices in product options`() {
        val eurBrand = brandBuilderProvider.get()
            .setShopCurrency(CurrencyUnit.EUR)
            .build()

        conversionRateRetriever.configureRate(USD, EUR, 2.0)

        val eurBrandUser = brandUserTesterFactory.signUp(brand = eurBrand)

        val onlyUsdProduct = productBuilderProvider.get()
            .setName("Only USD product")
            .setPrices(listOf(buildUsaPrice(wholesalePriceMinor = 10_00L)))
            .build(eurBrand)

        val onlyEURProduct = productBuilderProvider.get()
            .setName("Only EUR product")
            .setPrices(listOf(buildEuropePrice(wholesalePriceMinor = 5_00L)))
            .build(eurBrand)

        val eurAndUsdProduct = productBuilderProvider.get()
            .setName("EUR and USD product")
            .setPrices(
                listOf(
                    buildEuropePrice(wholesalePriceMinor = 20_00L),
                    buildUsaPrice(40_00L),
                ),
            )
            .build(eurBrand)

        elasticsearchTestHelper.indexProducts(listOf(onlyUsdProduct, onlyEURProduct, eurAndUsdProduct))

        val eligibleProductOptions = eurBrandUser
            .searchEligibleProducts(query = "product")
            .results
            .map { it.optionDetails.single() }

        assertThat(
            eligibleProductOptions.single { it.productOptionToken == onlyUsdProduct.options.single().token }.wholesalePrice,
        ).isEqualToEUR(20_00L)
        assertThat(
            eligibleProductOptions.single { it.productOptionToken == onlyEURProduct.options.single().token }.wholesalePrice,
        ).isEqualToEUR(5_00L)
        assertThat(
            eligibleProductOptions.single { it.productOptionToken == eurAndUsdProduct.options.single().token }
                .wholesalePrice,
        ).isEqualToEUR(20_00L)
    }

    @Test
    fun `search results contain international prices for product options`() {
        val priceUSD = ProductOption.Price(
            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
            wholesalePrice = moneyOf(10_00L, USD),
            retailPrice = moneyOf(20_00L, USD),
        )

        val priceCAN = ProductOption.Price(
            geoConstraint = GeoConstraint(country = ISO3166Alpha3.CAN),
            wholesalePrice = moneyOf(12_00, CAD.code),
            retailPrice = moneyOf(24_00, CAD.code),
        )

        val priceGBR = ProductOption.Price(
            geoConstraint = GeoConstraint(country = ISO3166Alpha3.GBR),
            wholesalePrice = moneyOf(8_00, GBP.code),
            retailPrice = moneyOf(16_00, GBP.code),
        )

        val product = productBuilderProvider.get()
            .setName("T-Shirt")
            .setPrices(listOf(priceUSD, priceCAN, priceGBR))
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val optionDetails = brandUser.searchEligibleProducts(query = "t-shirt").results.single().optionDetails.single()
        with(optionDetails.prices.single { it.geoConstraint == priceUSD.geoConstraint }) {
            assertThat(wholesalePrice).isEqualTo(priceUSD.wholesalePrice)
            assertThat(retailPrice).isEqualTo(priceUSD.retailPrice)
        }
        with(optionDetails.prices.single { it.geoConstraint == priceCAN.geoConstraint }) {
            assertThat(wholesalePrice).isEqualTo(priceCAN.wholesalePrice)
            assertThat(retailPrice).isEqualTo(priceCAN.retailPrice)
        }
        with(optionDetails.prices.single { it.geoConstraint == priceGBR.geoConstraint }) {
            assertThat(wholesalePrice).isEqualTo(priceGBR.wholesalePrice)
            assertThat(retailPrice).isEqualTo(priceGBR.retailPrice)
        }
    }

    @Test
    fun `can search products eligible for order without restrictions`() {
        val product = productBuilderProvider.get().setName("Flower Pot").build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val response = brandUser.searchEligibleProducts(query = "flower pot")
        assertThat(response.results.single().productToken).isEqualTo(product.token)
    }

    @Test
    fun `tokenized name search matches products with separators between tokens`() {
        val product = productBuilderProvider.get()
            .setName("Nylon Hair Ties | Small | Deluxe")
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val response = brandUser.searchEligibleProducts(query = "Nylon Hair Ties Small")
        assertThat(response.results.single().productToken).isEqualTo(product.token)
    }

    @Test
    fun `tokenized name search excludes products missing a query token`() {
        val matchingProduct = productBuilderProvider.get()
            .setName("Nylon Hair Ties | Small | Deluxe")
            .build(brand)
        val missingTokenProduct = productBuilderProvider.get()
            .setName("Nylon Hair Ties")
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(matchingProduct, missingTokenProduct))

        val response = brandUser.searchEligibleProducts(query = "Nylon Hair Ties Small")
        assertThat(response.results.map { it.productToken }).containsExactly(matchingProduct.token)
    }

    @Test
    fun `name search trims leading and trailing whitespace`() {
        val product = productBuilderProvider.get()
            .setName("Nylon Hair Ties")
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val response = brandUser.searchEligibleProducts(query = "  Nylon Hair Ties  ")
        assertThat(response.results.single().productToken).isEqualTo(product.token)
    }

    @Test
    fun `keyword matching`() {
        val p1 = productBuilderProvider.get().setName("Flower Pot").build(brand)
        val p2 = productBuilderProvider.get().setName("High-Quality Pot").build(brand)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2))

        val response1 = brandUser.searchEligibleProducts(query = "flower")
        assertThat(response1.results.single().productToken).isEqualTo(p1.token)

        val response2 = brandUser.searchEligibleProducts(query = "high", returnUnselectableProducts = true)
        assertThat(response2.results.single().productToken).isEqualTo(p2.token)
    }

    @Test
    fun `for non preorder orders, only non preorder products are returned`() {
        val p1 = productBuilderProvider.get().setName("Plant Pot").build(brand)
        val p2 = productBuilderProvider.get().setName("Plant Seed").build(brand)
        val p3 = productBuilderProvider.get().setName("Plant Fruit").makePreorderable().build(brand)
        val p4 = productBuilderProvider.get().setName("The future shade of a plant").makePreorderable().build(brand)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2, p3, p4))

        val response1 = brandUser.searchEligibleProducts(query = "plant")
        assertThat(response1.results).hasSize(4)

        val response2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.EXCEPT,
        )
        assertThat(response2.results.map { it.productToken }).containsExactlyInAnyOrder(p1.token, p2.token)
        val response3 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.EXCEPT,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response3, trues = listOf(p1, p2), falses = listOf(p3, p4))

        val response4 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
        )
        assertThat(response4.results.map { it.productToken }).containsExactlyInAnyOrder(p3.token, p4.token)
        val response5 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response5, trues = listOf(p3, p4), falses = listOf(p1, p2))
    }

    @Test
    fun `for preorder orders, only preorder products are returned`() {
        val p1 = productBuilderProvider.get()
            .setName("Plant Fruit")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        val p2 = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        val p3 = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .makePreorderable(expectedShipDate = clock.currentDateTime().plusDays(2))
            .build(brand)

        val p4 = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .makePreorderable(expectedShipWindowDays = 4)
            .build(brand)

        val p5 = productBuilderProvider.get().setName("Plant Pot").build(brand)
        val p6 = productBuilderProvider.get().setName("Plant Seed").build(brand)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2, p3, p4, p5, p6))

        val response1 = brandUser.searchEligibleProducts(query = "plant")
        assertThat(response1.results).hasSize(6)

        val response2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
        )
        assertThat(response2.results.map { it.productToken }).containsExactlyInAnyOrder(
            p1.token,
            p2.token,
            p3.token,
            p4.token,
        )
        val response3 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response3, trues = listOf(p1, p2, p3, p4), falses = listOf(p5, p6))

        val response4 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
        )
        assertThat(response4.results.map { it.productToken }).containsExactlyInAnyOrder(p1.token, p2.token)
        with(response4.results.single { it.productToken == p2.token }) {
            assertThat(preorderable).isTrue()
            assertThat(expectedShipDate).isEqualTo(
                clock.currentDateTime().plusDays(30).setTimeForPreorderDates().millis,
            )
            assertThat(expectedShipWindowDays).isEqualTo(2)
        }
        val response5 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response5, trues = listOf(p1, p2), falses = listOf(p3, p4, p5, p6))

        val response6 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p3.getExpectedShippingWindow(),
        )
        assertThat(response6.results.map { it.productToken }).containsExactlyInAnyOrder(p3.token)
        val response7 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p3.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response7, trues = listOf(p3), falses = listOf(p1, p2, p4, p5, p6))
    }

    @Test
    fun `for preorder orders, products are filtered by option orderability fields`() {
        val earlierExpectedShipDate = clock.currentDateTime()
        val laterShipDate = clock.currentDateTime().plusDays(2)
        val expectedShipWindowDaysToUse = 2

        val pUnselectable = productBuilderProvider.get()
            .setName("Unselectable plant")
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .build(brand)

        val p1 = productBuilderProvider.get()
            .setName("Plant Fruit")
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = earlierExpectedShipDate,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = laterShipDate,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
            )
            .build(brand)

        val p2 = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = earlierExpectedShipDate,
                expectedShipWindowDays = expectedShipWindowDaysToUse,
            )
            .build(brand)

        val p3 = productBuilderProvider.get()
            .setName("The future shade of a plant")
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = PREORDER,
                expectedShipDate = laterShipDate,
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(pUnselectable, p1, p2, p3))

        val response2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getOption("S").getExpectedShippingWindow(),
        )

        assertThat(response2.results.map { it.productToken }).containsExactlyInAnyOrder(p1.token, p2.token)
        // For p1, the first returned option should be the small option as its the only one with the right shipping window.
        with(response2.results.single { it.productToken == p1.token }.optionDetails.first()) {
            assertThat(productOptionToken).isEqualTo(p1.getOption("S").token!!)
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(earlierExpectedShipDate.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays!!.toInt()).isEqualTo(expectedShipWindowDaysToUse)
        }
        // For p2, the first returned option should be the medium option as its the only one with the right shipping window
        with(response2.results.single { it.productToken == p2.token }.optionDetails.first()) {
            assertThat(productOptionToken).isEqualTo(p2.getOption("M").token!!)
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(earlierExpectedShipDate.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays!!.toInt()).isEqualTo(expectedShipWindowDaysToUse)
        }

        val response3 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getOption("S").getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        val reponse3ProductTokens = response3.results.map { it.productToken }
        assertThat(reponse3ProductTokens.take(2)).containsExactlyInAnyOrder(p1.token, p2.token)
        assertThat(reponse3ProductTokens.takeLast(2)).containsExactlyInAnyOrder(pUnselectable.token, p3.token)
        assertOptionSelectabilityAndOrderingOfResults(
            response3,
            productsToTrueOptionsTokens = mapOf(
                p1.token!! to listOf(p1.getOption("S").token!!),
                p2.token!! to listOf(p2.getOption("M").token!!),
            ),
            productsToFalseOptionsTokens = mapOf(
                p1.token!! to listOf(p1.getOption("M").token!!),
                p2.token!! to listOf(p2.getOption("S").token!!),
            ),
        )

        val response4 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p3.getExpectedShippingWindow(),
        )
        assertThat(response4.results.map { it.productToken }).containsExactly(p3.token)
        with(response4.results.single { it.productToken == p3.token }.optionDetails.single()) {
            assertThat(productOptionToken).isEqualTo(p3.options.single().token!!)
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(laterShipDate.setTimeForPreorderDates().millis)
            assertThat(expectedShipWindowDays!!.toInt()).isEqualTo(0)
        }

        val response5 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p3.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        assertOptionSelectabilityAndOrderingOfResults(
            response5,
            productsToTrueOptionsTokens = mapOf(
                p3.token!! to listOf(p3.options.single().token!!),
            ),
        )
    }

    @Test
    fun `selectable products should be ranked before unselectable products`() {
        val p1 = productBuilderProvider.get()
            .setName("Plant A")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        val p2 = productBuilderProvider.get()
            .setName("Plant B")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        val p3 = productBuilderProvider.get()
            .setName("Plant C")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        val p4 = productBuilderProvider.get().setName("Plant D").build(brand)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2, p3, p4))

        val response1 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response1, trues = listOf(p1, p2, p3), falses = listOf(p4))

        // p2 should be unselectable now because it has a different shipping window than p1
        brandUser.updateProduct(
            p2.copy(
                expectedShipWindowDays = 4,
                options = p2.options.map { it.copy(expectedShipWindowDays = 4) },
            ),
        )

        val response2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response2, trues = listOf(p1, p3), falses = listOf(p2, p4))
    }

    @Test
    fun `products should be ranked by sortBy when selectability is the same`() {
        val p1 = productBuilderProvider.get()
            .setName("Plant A")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, SECONDS)

        val p2 = productBuilderProvider.get()
            .setName("Plant B")
            .makePreorderable(expectedShipWindowDays = 2)
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2))

        val defaultResponse = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(defaultResponse, trues = listOf(p1, p2))
        // default is updated_at
        assertThat(defaultResponse.results.map { it.productToken }).isEqualTo(listOf(p2.token, p1.token))

        val createdResponse = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            sortBy = RECENTLY_CREATED,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(createdResponse, trues = listOf(p1, p2))
        assertThat(createdResponse.results.map { it.productToken }).isEqualTo(listOf(p2.token, p1.token))

        val aToZResponse = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            sortBy = A_TO_Z,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(aToZResponse, trues = listOf(p1, p2))
        assertThat(aToZResponse.results.map { it.productToken }).isEqualTo(listOf(p1.token, p2.token))

        // modifying p1
        clock.advance(1, DAYS)
        brandUser.updateProduct(p1.copy(name = "Plant A modified"))
        elasticsearchTestHelper.indexProducts(listOf(p1))

        val defaultResponse2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(defaultResponse2, trues = listOf(p1, p2))
        // default is updated_at
        assertThat(defaultResponse2.results.map { it.productToken }).isEqualTo(listOf(p1.token, p2.token))

        val createdResponse2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            sortBy = RECENTLY_CREATED,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(createdResponse2, trues = listOf(p1, p2))
        assertThat(createdResponse2.results.map { it.productToken }).isEqualTo(listOf(p2.token, p1.token))

        val aToZResponse2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            sortBy = A_TO_Z,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(aToZResponse2, trues = listOf(p1, p2))
        assertThat(aToZResponse2.results.map { it.productToken }).isEqualTo(listOf(p1.token, p2.token))
    }

    @Test
    fun `pagination works correctly, no items are missed or repeated`() {
        val expectedShipDate = clock.currentDateTime().plusDays(30)
        val p1 = productBuilderProvider.get()
            .setName("Plant A")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, DAYS)
        val p2 = productBuilderProvider.get()
            .setName("Plant B")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)

        clock.advance(1, DAYS)
        val p3 = productBuilderProvider.get()
            .setName("Plant C")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, DAYS)
        val p4 = productBuilderProvider.get()
            .setName("Plant D")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)

        clock.advance(1, DAYS)
        val p5 = productBuilderProvider.get()
            .setName("Plant E")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, DAYS)
        val p6 = productBuilderProvider.get()
            .setName("Plant F")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)
        clock.advance(1, DAYS)

        val p7 = productBuilderProvider.get()
            .setName("Plant G")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 2)
            .build(brand)

        clock.advance(1, DAYS)
        val p8 = productBuilderProvider.get()
            .setName("Plant H")
            .makePreorderable(expectedShipDate = expectedShipDate, expectedShipWindowDays = 4)
            .build(brand)

        clock.advance(1, DAYS)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2, p3, p4, p5, p6, p7, p8))

        // p1, p3, p5, p7 are selectable and appear on first two pages
        val response1 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
            pageNumber = 1,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response1, trues = listOf(p7, p5))

        val response2 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
            pageNumber = 2,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response2, trues = listOf(p3, p1))

        // p2, p4, p6, p8 are not selectable and appear on last two pages
        val response3 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
            pageNumber = 3,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response3, falses = listOf(p8, p6))

        val response4 = brandUser.searchEligibleProducts(
            query = "plant",
            preorderFilter = PreorderFilter.ONLY,
            shippingWindowFilter = p1.getExpectedShippingWindow(),
            returnUnselectableProducts = true,
            pageNumber = 4,
            pageSize = 2,
        )
        assertSelectabilityAndOrderingOfResults(response4, falses = listOf(p4, p2))
    }

    @Test
    fun `not available to be sold individually options are collapsed into fake pre-packs`() {
        val p1 = productBuilderProvider.get().setName("Normal Product").build(brand)
        val (p2, _) = prePackProductBuilderProvider.get()
            .withProduct { productBuilderProvider.get().setName("Simple Pre-Pack Product") }
            .setPackName("the pack")
            .build(brandUser)

        val p3 = productBuilderProvider.get()
            .setName("Complex Pre-Pack Product")
            .withVariations(
                listOf(
                    ProductVariation("Color", "Red"),
                    ProductVariation("Color", "Blue"),
                    ProductVariation("Size", "S"),
                    ProductVariation("Size", "M"),
                    ProductVariation("Size", "L"),
                    ProductVariation("Size", "XL"),
                ),
            )
            .build(brand)

        prePackProductBuilderProvider.get()
            .fromProduct(p3)
            .build(brandUser, otherVariations = mapOf("Color" to "Blue"))

        elasticsearchTestHelper.indexProducts(listOf(p1, p2, p3))

        val response1 = brandUser.searchEligibleProducts(
            query = "product",
            preorderFilter = PreorderFilter.EXCEPT,
            mergePrePacksIntoOptions = true,
        )

        assertThat(response1.results.single { it.productToken == p1.token }.optionDetails).hasSize(1)
        with(response1.results.single { it.productToken == p2.token }.optionDetails.single()) {
            assertThat(productOptionToken).matches { it.isFakeProductOptionToken() }
            assertThat(name).isEqualTo("the pack: 1–2–2–1; S–XL")
            assertThat(unitCountPerCartItem).isEqualTo(6L)
            assertThat(unitMultiplier).isEqualTo(1)
        }
        with(response1.results.single { it.productToken == p3.token }.optionDetails) {
            assertThat(single { it.productOptionToken!!.isFakeProductOptionToken() }.name)
                .isEqualTo("1–2–2–1; S–XL")
            assertThat(filter { !it.productOptionToken!!.isFakeProductOptionToken() }.map { it.name })
                .containsExactlyInAnyOrder("Red / S", "Red / M", "Red / L", "Red / XL")
        }
        val response2 = brandUser.searchEligibleProducts(
            query = "product",
            preorderFilter = PreorderFilter.EXCEPT,
            mergePrePacksIntoOptions = true,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response2, trues = listOf(p1, p2, p3))

        val response3 = brandUser.searchEligibleProducts(
            query = "product",
            preorderFilter = PreorderFilter.EXCEPT,
            mergePrePacksIntoOptions = false,
        )

        assertThat(response3.results.single { it.productToken == p1.token }.optionDetails).hasSize(1)
        with(response3.results.single { it.productToken == p2.token }.optionDetails) {
            assertThat(this).allMatch { !it.productOptionToken!!.isFakeProductOptionToken() }
            assertThat(this).hasSize(4)
        }
        with(response3.results.single { it.productToken == p3.token }.optionDetails) {
            assertThat(this).allMatch { !it.productOptionToken!!.isFakeProductOptionToken() }
            assertThat(this).hasSize(8)
        }

        val response4 = brandUser.searchEligibleProducts(
            query = "product",
            preorderFilter = PreorderFilter.EXCEPT,
            mergePrePacksIntoOptions = false,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(response4, trues = listOf(p1, p2, p3))
    }

    @Test
    fun `soft deleted products are not returned`() {
        val p1 = productBuilderProvider.get().build(brand)
        val p2 = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.SOFT_DELETED)
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(p1, p2))

        val response1 = brandUser.searchEligibleProducts(query = "")
        assertThat(response1.results.map { it.productToken }).containsExactlyInAnyOrder(p1.token)

        val response2 = brandUser.searchEligibleProducts(query = "", returnUnselectableProducts = true)
        assertThat(response2.results.map { it.productToken }).containsExactlyInAnyOrder(p1.token)
    }

    @Test
    fun `open-sizing products are not returned when flag is set`() {
        val regularProduct = productBuilderProvider.get().build(brand)
        val openSizingProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .withVariations(
                listOf(
                    ProductVariation("color", "blue"),
                    ProductVariation("size", "small"),
                ),
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(regularProduct, openSizingProduct))

        // Open sizing products are returned when the flag is not set
        val regularSearch = brandUser.searchEligibleProducts(query = "")
        assertThat(regularSearch.results.map { it.productToken })
            .containsExactlyInAnyOrder(regularProduct.token, openSizingProduct.token)

        // Open sizing products are not returned for both types of requests even if the return unselectable products flag
        // is set since this is a temporary block until invoicing supports recommending open sizing prodcuts
        val searchExcludingOpenSizing = brandUser.searchEligibleProducts(query = "", excludeOpenSizingProducts = true)
        assertThat(searchExcludingOpenSizing.results.map { it.productToken }).containsExactlyInAnyOrder(
            regularProduct.token,
        )

        val searchExcludingOpenSizingWithUnreturnableProducts = brandUser.searchEligibleProducts(
            query = "",
            excludeOpenSizingProducts = true,
            returnUnselectableProducts = true,
        )
        assertThat(searchExcludingOpenSizingWithUnreturnableProducts.results.map { it.productToken })
            .containsExactlyInAnyOrder(regularProduct.token)
    }

    @Test
    fun `customizable products are not returned when flag is set`() {
        val regularProduct = productBuilderProvider.get().build(brand)
        val customizableProduct = productBuilderProvider.get()
            .addProductCustomization(
                ProductCustomization(
                    fieldName = "Engraving",
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(4_50L, USD),
                        ),
                    ),
                    instructions = "Active Customization",
                    retailerInputMaxChars = 50L,
                    type = CustomizationType.TEXT,
                    active = true,
                ),
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(regularProduct, customizableProduct))

        // Customizable products are returned when the flag is not set
        val regularSearch = brandUser.searchEligibleProducts(query = "")
        assertThat(regularSearch.results.map { it.productToken })
            .containsExactlyInAnyOrder(regularProduct.token, customizableProduct.token)

        // Customizable products are not returned for both types of requests even if the return unselectable products flag
        // is set since this is a temporary block until invoicing supports customizable prodcuts
        val searchExcludingCustomizable =
            brandUser.searchEligibleProducts(query = "", excludeCustomizableProducts = true)
        assertThat(searchExcludingCustomizable.results.map { it.productToken })
            .containsExactlyInAnyOrder(regularProduct.token)

        val searchExcludingCustomizableWithUnreturnableProducts = brandUser.searchEligibleProducts(
            query = "",
            excludeCustomizableProducts = true,
            returnUnselectableProducts = true,
        )
        assertThat(searchExcludingCustomizableWithUnreturnableProducts.results.map { it.productToken })
            .containsExactlyInAnyOrder(regularProduct.token)

        // deactivating all the customization will allow this product to be returned
        brandUser.updateProduct(
            customizableProduct.copy(
                customizations = customizableProduct.customizations.map { it.copy(active = false) },
            ),
        )
        elasticsearchTestHelper.indexProducts(listOf(customizableProduct))
        val searchAfterDeactivatingAllCustomizations = brandUser.searchEligibleProducts(
            query = "",
            excludeCustomizableProducts = true,
            returnUnselectableProducts = true,
        )
        assertThat(searchAfterDeactivatingAllCustomizations.results.map { it.productToken })
            .containsExactlyInAnyOrder(regularProduct.token, customizableProduct.token)
    }

    @Test
    fun `sales paused products are not returned when excludeNotForSale flag is set`() {
        val regularProduct = productBuilderProvider.get().build(brand)
        val salesPausedProduct = productBuilderProvider.get()
            .setAvailableUnits(0)
            .setAllowSalesWhenOutOfStock(false)
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(regularProduct, salesPausedProduct))

        // sales paused product is returned when the flag is not set
        var searchResponse = brandUser.searchEligibleProducts(query = "")
        assertThat(searchResponse.results.map { it.productToken })
            .containsExactlyInAnyOrder(regularProduct.token, salesPausedProduct.token)

        // sales paused product is not returned when flag is set
        searchResponse = brandUser.searchEligibleProducts(query = "", excludeNotForSaleProducts = true)
        assertThat(searchResponse.results.map { it.productToken }).containsExactlyInAnyOrder(regularProduct.token)

        // sales paused product is returned but not selectable when selectability is set
        searchResponse = brandUser.searchEligibleProducts(
            query = "",
            excludeNotForSaleProducts = true,
            returnUnselectableProducts = true,
        )
        assertSelectabilityAndOrderingOfResults(
            searchResponse,
            trues = listOf(regularProduct),
            falses = listOf(salesPausedProduct),
        )
    }

    @Test
    fun `backorder and out of stock items are returned`() {
        val backorderProduct = productBuilderProvider.get()
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(7).millis)
            .build(brand)

        val outOfStockProduct = productBuilderProvider.get()
            .setAvailableUnits(0)
            .setAllowSalesWhenOutOfStock(false)
            .build(brand)

        val forSaleProduct = productBuilderProvider.get()
            .build(brand)

        assertThat(backorderProduct.state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(outOfStockProduct.state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(forSaleProduct.state).isEqualTo(Product.State.FOR_SALE)

        elasticsearchTestHelper.indexProducts(listOf(backorderProduct, outOfStockProduct, forSaleProduct))

        val response1 = brandUser.searchEligibleProducts(query = "")
        assertThat(response1.results.map { it.productToken })
            .containsExactlyInAnyOrder(backorderProduct.token, outOfStockProduct.token, forSaleProduct.token)

        val response2 = brandUser.searchEligibleProducts(query = "", returnUnselectableProducts = true)
        assertSelectabilityAndOrderingOfResults(
            response2,
            trues = listOf(backorderProduct, outOfStockProduct, forSaleProduct),
        )
    }

    @Test
    fun `search eligible response includes the product selling methods string`() {
        val openSizingProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(12L)
            .withVariations(
                listOf(
                    ProductVariation("color", "blue"),
                    ProductVariation("size", "small"),
                ),
            )
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(openSizingProduct))

        val openSizingResult = brandUser.searchEligibleProducts(query = "")
        assertThat(
            openSizingResult.results.single { it.productToken == openSizingProduct.token }
                .productSellingMethodsCsv,
        ).isEqualTo("Open sizing")

        val regularProduct = productBuilderProvider.get().build(brand)

        elasticsearchTestHelper.indexProducts(listOf(openSizingProduct, regularProduct))

        val regularResult = brandUser.searchEligibleProducts(query = "")
        assertThat(
            regularResult.results.single { it.productToken == regularProduct.token }
                .productSellingMethodsCsv,
        ).isEqualTo("Case pack")

        val (prePackProduct, _) = prePackProductBuilderProvider.get()
            .withProduct { setName("Pre-Pack Product").setPricesByWholesale(10_00L) }
            .setPackName("the pack")
            .build(brandUser)

        elasticsearchTestHelper.indexProducts(listOf(openSizingProduct, regularProduct, prePackProduct))

        val prePackResult = brandUser.searchEligibleProducts(query = "")
        assertThat(
            prePackResult.results.single { it.productToken == prePackProduct.token }
                .productSellingMethodsCsv,
        ).isEqualTo("Prepack, Case pack")

        val byTheItemProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(openSizingProduct, regularProduct, prePackProduct, byTheItemProduct))

        val byTheItemProductResult = brandUser.searchEligibleProducts(query = "")
        assertThat(
            byTheItemProductResult.results.single { it.productToken == byTheItemProduct.token }
                .productSellingMethodsCsv,
        ).isEqualTo("By the item")
    }

    @Test
    fun `search eligible response includes the min order quantity`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setMinOrderQuantity(12L)
            .build(brand)

        elasticsearchTestHelper.indexProducts(listOf(product))

        val response = brandUser.searchEligibleProducts(query = "")
        assertThat(
            response.results.single { it.productToken == product.token }
                .optionDetails.single().minOrderQuantity,
        ).isEqualTo(12)
    }

    @Test
    fun `eligible products search can sort by created_at and shows expectedShippingDate string`() {
        val expectedShipDate = clock.currentDateTime().plusDays(5)
        val expectedShipWindowDays = 5

        val oldestProduct = productBuilderProvider.get()
            .build(brand)
        clock.advance(1000L) // incrementing updatedAt timestamp between entities
        val uniformShippingProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "L")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
            )
            .build(brand)
        clock.advance(1000L)
        val newestProduct = productBuilderProvider.get()
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                orderabilityType = PREORDER,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
            )
            .addOrderabilityProductOption(
                productVariants = listOf(ProductVariation("Size", "M")),
                orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            )
            .build(brand)

        // update firstProduct so it comes first in the default-ordered results
        clock.advance(1000L)
        brandUser.updateProduct(oldestProduct.copy(name = "updated"))

        elasticsearchTestHelper.indexProducts(listOf(oldestProduct, uniformShippingProduct, newestProduct))

        val updatedAtOrderResponse = brandUser.searchEligibleProducts(query = "")
        assertThat(updatedAtOrderResponse.results.map { it.productToken })
            .containsExactly(
                // most recently updated
                oldestProduct.token,
                newestProduct.token,
                uniformShippingProduct.token,
            )

        val recentlyCreatedOrderResponse = brandUser.searchEligibleProducts(
            query = "",
            sortBy = RECENTLY_CREATED,
        )
        with(recentlyCreatedOrderResponse) {
            assertThat(results.map { it.productToken })
                .containsExactly(
                    // most recently created
                    newestProduct.token,
                    uniformShippingProduct.token,
                    oldestProduct.token,
                )

            // expectedShippingDateMessage validation
            assertThat(results.first().expectedShippingDateMessage)
                .isEqualTo("Multiple ship dates")
            assertThat(results[1].expectedShippingDateMessage)
                .isEqualTo("Ships Jan 6 - 11, 2016")
            assertThat(results.last().expectedShippingDateMessage)
                .isNull()
        }
    }

    @Test
    @RunJobs
    fun `includes available inventory quantities`() {
        val product1 = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .build(brand)
        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .addProductOption(listOf(ProductVariation("color", "red")), "red")
            .addProductOption(listOf(ProductVariation("color", "blue")), "blue")
            .build(brand)

        brandUser.updateOnHandInventories(
            mapOf(
                product1.getDefaultOption().token!! to 20L,
                product2.redOption().token!! to 10L,
                // blue option remains untracked
            ),
        )

        elasticsearchTestHelper.indexProducts(listOf(product1, product2))

        with(brandUser.searchEligibleProducts(query = "").productOptionAvailableInventory) {
            assertThat(getValue(product1.getDefaultOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = 20L,
                    type = InventoryQuantity.Type.QUANTITY,
                ),
            )
            assertThat(getValue(product2.redOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = 10L,
                    type = InventoryQuantity.Type.QUANTITY,
                ),
            )
            assertThat(getValue(product2.blueOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = null,
                    type = InventoryQuantity.Type.UNTRACKED,
                ),
            )
        }

        inventoryServiceClient.adjustCommittedUnits(
            "i_001",
            product1.token!!.toToken(),
            mapOf(product1.getDefaultOption().token!!.toToken<PRODUCT_OPTION>() to InventoryAdjustment.Adjustment(4)),
        )
        inventoryServiceClient.adjustCommittedUnits(
            "i_002",
            product2.token!!.toToken(),
            mapOf(
                product2.redOption().token!!.toToken<PRODUCT_OPTION>() to InventoryAdjustment.Adjustment(2),
                product2.blueOption().token!!.toToken<PRODUCT_OPTION>() to InventoryAdjustment.Adjustment(5),
            ),
        )

        val response = brandUser.searchEligibleProducts(query = "")
        assertThat(response.results.map { it.productToken }).containsExactlyInAnyOrder(product1.token, product2.token)
        with(response.productOptionAvailableInventory) {
            assertThat(getValue(product1.getDefaultOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = 16L, // 20 - 4
                    type = InventoryQuantity.Type.QUANTITY,
                ),
            )
            assertThat(getValue(product2.redOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = 8L, // 10 - 2
                    type = InventoryQuantity.Type.QUANTITY,
                ),
            )
            assertThat(getValue(product2.blueOption().token!!)).isEqualTo(
                InventoryQuantity(
                    quantity = null,
                    type = InventoryQuantity.Type.UNTRACKED,
                ),
            )
        }
    }

    @Test
    fun `eligible products can be filtered by brand product tag tokens`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        brandUser.createBrandProductTag(
            productToken = product1.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1"),
            ),
        ).brandProductTags

        val allTags = brandUser.createBrandProductTag(
            productToken = product2.token!!.toToken(),
            createBrandProductTagRequest = CreateBrandProductTagRequest(
                tagNames = listOf("tag-1", "tag-2"),
            ),
        ).brandProductTags

        val tag1Token = allTags.single { it.name == "tag-1" }.token!!
        val tag2Token = allTags.single { it.name == "tag-2" }.token!!

        elasticsearchTestHelper.indexProducts(listOf(product1, product2))

        // should all products since they all have tag-1
        val searchResponse1 = brandUser.searchEligibleProducts(
            query = "",
            brandProductTagTokensFilter = listOf(
                tag1Token,
            ),
        )
        assertThat(searchResponse1.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                product1.token,
                product2.token,
            )

        // should return the same results as the previous search since it is a OR filter (tag1 OR tag2)
        val searchResponse2 = brandUser.searchEligibleProducts(
            query = "",
            brandProductTagTokensFilter = listOf(
                tag1Token,
                tag2Token,
            ),
        )
        assertThat(searchResponse2.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                product1.token,
                product2.token,
            )

        // should return only product2 since it is the only one with tag-2
        val searchResponse3 = brandUser.searchEligibleProducts(
            query = "",
            brandProductTagTokensFilter = listOf(
                tag2Token,
            ),
        )
        assertThat(searchResponse3.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                product2.token,
            )
    }

    @Test
    fun `eligible products can exclude products that are present in product based collections`() {
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)
        val product3 = productBuilderProvider.get().build(brand)
        val productNoCollection1 = productBuilderProvider.get().build(brand)
        val productNoCollection2 = productBuilderProvider.get().build(brand)

        val collection1 = serviceEventFixture.createProductBasedCollection(
            products = listOf(product1.token!!.toToken()),
            brandToken = brandUser.getBrandToken(),
        )

        val collection2 = serviceEventFixture.createProductBasedCollection(
            products = listOf(product1, product2).map { it.token!!.toToken() },
            brandToken = brandUser.getBrandToken(),
        )

        val collection3 = serviceEventFixture.createProductBasedCollection(
            products = listOf(product1, product3).map { it.token!!.toToken() },
            brandToken = brandUser.getBrandToken(),
        )

        elasticsearchTestHelper.indexProducts(
            listOf(product1, product2, product3, productNoCollection1, productNoCollection2),
        )

        // should return all products since we didn't exclude any collection
        val searchResponse0 = brandUser.searchEligibleProducts(
            query = "",
            excludeProductBasedCollectionTokens = listOf(),
        )
        assertThat(searchResponse0.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                product1.token,
                product2.token,
                product3.token,
                productNoCollection1.token,
                productNoCollection2.token,
            )

        // should return only product2, product3, productNoCollection1 and productNoCollection2 since they are not in collection1
        val searchResponse1 = brandUser.searchEligibleProducts(
            query = "",
            excludeProductBasedCollectionTokens = listOf(
                collection1.token.id,
            ),
        )
        assertThat(searchResponse1.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                product2.token,
                product3.token,
                productNoCollection1.token,
                productNoCollection2.token,
            )

        // should return only product3 and productNoCollection1 and productNoCollection2 since they are not in collection2
        val searchResponse2 = brandUser.searchEligibleProducts(
            query = "",
            excludeProductBasedCollectionTokens = listOf(
                collection2.token.id,
            ),
        )
        assertThat(searchResponse2.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                product3.token,
                productNoCollection1.token,
                productNoCollection2.token,
            )

        // considering that collection1 and collection2 have product1 and product2
        // should return only product3, productNoCollection1 and productNoCollection2 since they are not in any collection
        val searchResponse3 = brandUser.searchEligibleProducts(
            query = "",
            excludeProductBasedCollectionTokens = listOf(
                collection1.token.id,
                collection2.token.id,
            ),
        )
        assertThat(searchResponse3.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                product3.token,
                productNoCollection1.token,
                productNoCollection2.token,
            )

        // should return only productNoCollection1 and productNoCollection2 since they are not in any collection
        val searchResponse4 = brandUser.searchEligibleProducts(
            query = "",
            excludeProductBasedCollectionTokens = listOf(
                collection1.token.id,
                collection2.token.id,
                collection3.token.id,
            ),
        )
        assertThat(searchResponse4.results.map { it.productToken })
            .containsExactlyInAnyOrder(
                productNoCollection1.token,
                productNoCollection2.token,
            )
    }

    @Test
    @RunJobs
    fun `search eligible response includes product option state`() {
        val product = productBuilderProvider.get()
            .setName("Canvas Bucket Hat")
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Camel")),
                brandCode = "ACC-0003",
            )
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Blue")),
                brandCode = "ACC-0003B",
            )
            .build(brand)

        val updatedProduct = brandUser.updateProduct(
            product.copy(
                options = product.options.map { option ->
                    if (option == product.getOption("Blue")) {
                        option.copy(
                            lifecycleState = Product.LifecycleState.UNPUBLISHED,
                            state = Product.State.NOT_FOR_SALE,
                        )
                    } else {
                        option
                    }
                },
            ),
        ).product!!

        elasticsearchTestHelper.indexProducts(listOf(updatedProduct))

        val response = brandUser.searchEligibleProducts(
            query = "Canvas",
            includeAllProductOptions = true,
        )

        val optionDetailsByName = response.results.single().optionDetails.associateBy { it.name }
        with(optionDetailsByName.getValue("Camel")) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        }
        with(optionDetailsByName.getValue("Blue")) {
            assertThat(state).isEqualTo(Product.State.NOT_FOR_SALE)
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.UNPUBLISHED)
        }
    }

    private fun assertSelectabilityAndOrderingOfResults(
        response: SearchEligibleProductsResponse,
        trues: List<Product> = listOf(),
        falses: List<Product> = listOf(),
    ) {
        assertThat(
            response.results.associate { product ->
                product.productToken to product.isSelectable()
            },
        ).isEqualTo(trues.associate { it.token to true } + falses.associate { it.token to false })

        // selectable items should be ranked before unselectable items
        assertThat(response.results.take(trues.size)).allMatch { it.isSelectable() }
        assertThat(response.results.takeLast(falses.size)).allMatch { !it.isSelectable() }
    }

    private fun assertOptionSelectabilityAndOrderingOfResults(
        response: SearchEligibleProductsResponse,
        productsToTrueOptionsTokens: Map<String, List<String>>,
        productsToFalseOptionsTokens: Map<String, List<String>> = mapOf(),
    ) {
        val trueProducts = productsToTrueOptionsTokens.keys
        val falseProducts = response.results.map { it.productToken }.subtract(trueProducts)
        assertThat(
            response.results.associate { product ->
                product.productToken to product.hasSelectableOption()
            },
        ).isEqualTo(trueProducts.associateWith { true } + falseProducts.associateWith { false })

        // selectable items should be ranked before unselectable items
        assertThat(response.results.take(trueProducts.size)).allMatch { it.hasSelectableOption() }
        assertThat(response.results.takeLast(falseProducts.size)).allMatch { !it.hasSelectableOption() }

        for (product in response.results) {
            val trueOptions = productsToTrueOptionsTokens[product.productToken] ?: listOf()
            val falseOptions = productsToFalseOptionsTokens[product.productToken]
                ?: product.optionDetails.map { it.productOptionToken }.subtract(trueOptions)

            assertThat(
                product.optionDetails.associate { option ->
                    option.productOptionToken to option.isSelectable
                },
            ).isEqualTo(trueOptions.associateWith { true } + falseOptions.associateWith { false })

            // selectable items should be ranked before unselectable items
            assertThat(product.optionDetails.take(trueOptions.size)).allMatch { it.isSelectable!! }
            assertThat(product.optionDetails.takeLast(falseOptions.size)).allMatch { !it.isSelectable!! }
        }
    }

    private fun SearchEligibleProductsResponse.ProductDetail.isSelectable(): Boolean {
        return optionDetails.mapNotNullToSet { it.isSelectable }.single()
    }

    private fun SearchEligibleProductsResponse.ProductDetail.hasSelectableOption(): Boolean {
        return optionDetails.any { it.isSelectable!! }
    }
}
