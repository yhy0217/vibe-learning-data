package com.faire.layout_compiler.product_tiles

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.brand.createShopPreferences
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.LocaleKey.Companion.GERMAN
import com.faire.localization.StringTranslator
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.currency.CurrencyUnit.CAD
import com.faire.proto.data.Brand
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.PromotedTypeList
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.scope.LegacyRenderingConfig
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

@TagProductArea(ProductArea.PRODUCT_TILE)
@MiskTest(startService = true)
internal class GenericLayoutLeanProductTileAdapterTest : BaseLayoutLeanProductTileAdapterTest() {
    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    override fun toProductTileDataWithBrands(
        layoutProducts: List<LayoutProduct>,
        brand: BrandEvent,
        renderingConfig: LegacyRenderingConfig,
    ): ProductTileDataWithBrands {
        return layoutRpcProductTileDataWithBrandsProducerGraph.produce(
            productTokens = layoutProducts.map { it.token!!.toToken() },
            productsAlreadyEnhanced = false,
            productsByRenderingConfig = mapOf(renderingConfig to layoutProducts.map { it.token!!.toToken() }),
            retrievalAndRankingDebugInfo = null,
            shouldComputeBrandRatings = true,
            products = layoutProducts.map { createProduct(it.token!!.toToken()) },
            displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
        )
    }

    private fun createProduct(
        token: Token<PRODUCT>,
        isPromoted: Boolean = false,
        promotedTypeList: PromotedTypeList = PromotedTypeList(promotedTypes = listOf()),
        impressionId: String? = null,
    ): ProductForEnrichment {
        val rpcProduct = RpcProductProto(
            token = token.id,
            isPromoted = isPromoted,
            promotedTypeList = promotedTypeList,
            productCandidateId = impressionId,
        )
        return ProductForEnrichment.fromProto(rpcProduct)
    }
}

@TagProductArea(ProductArea.PRODUCT_TILE)
internal abstract class BaseLayoutLeanProductTileAdapterTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    internal lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent

    private lateinit var beverageProduct: ProductEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(
            name = "Coffee Brand",
            firstOrderMinimumAmountCents = 200_00,
            reorderMinimumAmountCents = 100_00,
            shipsFromCountry = Country.USA,
            forbidsOnlineOnlyRetailers = true,
            initialProductCount = 0,
        )
        val image1 = testSetupHelper.createImage(
            imagePath = "image1",
        )
        beverageProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Blue Mountain Coffee",
            taxonomyType = "Coffee Type",
            makerBestSeller = true,
            description = "Some description",
            createProductOption = false,
        )

        testSetupHelper.createProductOption(
            productToken = beverageProduct.token,
            prices = listOf(buildUSD(10, 20), buildEUR(8, 10), buildGBP(7, 10)),
            brandCode = "A",
            brandToken = beverageProduct.brandToken,
            images = listOf(image1),
        )
    }

    @Test
    fun `product has lifecycle state`() {
        val lifecycleBrand = testSetupHelper.createBrand(name = "Lifecycle", initialProductCount = 0)
        val retailerUserTester = retailerUserTesterFactory.create()
        val products = listOf(
            Product.State.FOR_SALE,
            Product.State.NOT_FOR_SALE,
        ).map { state ->
            val productEvent = testSetupHelper.createProductForBrand(
                brandToken = lifecycleBrand.token,
                state = state,
            )
            testSetupHelper.getLayoutProduct(productEvent)
        }

        val discoverProductTiles = retailerUserTester.inSession {
            toProductTileDataWithBrands(
                layoutProducts = products,
                brand = lifecycleBrand,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            )
        }.products.values.single()

        val evaluateProductTiles = retailerUserTester.inSession {
            toProductTileDataWithBrands(
                layoutProducts = products,
                brand = lifecycleBrand,
                renderingConfig = LegacyRenderingConfig.EVALUATE,
            )
        }.products.values.single()

        fun validateProductTiles(productTiles: List<ProductTileData>) {
            assertThat(productTiles.map { it.product?.state }).containsExactly(
                Product.State.FOR_SALE,
                Product.State.NOT_FOR_SALE,
            )
            assertThat(productTiles.first().availabilityInfo).isNull()
            assertThat(productTiles.last().availabilityInfo).isEqualTo("Unavailable")
        }

        validateProductTiles(discoverProductTiles)
        validateProductTiles(evaluateProductTiles)
    }

    @Test
    fun `prepack product is enhanced with fake options and generate quickAdd correctly`() {
        val prepackProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Tasseled cardigan Pack A",
            createProductOption = false,
        )
        createSizeVariations(prepackProduct, brand)

        val promoPrepackProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Tasseled cardigan Pack B",
            createProductOption = false,
        )
        createSizeVariations(promoPrepackProduct, brand)

        val collection = testSetupHelper.createPrepack(
            prepackProduct.token,
            prepackProduct.brandToken,
            listOf(1L, 2L, 2L, 1L),
        )
        val promoCollection = testSetupHelper.createPrepack(
            promoPrepackProduct.token,
            promoPrepackProduct.brandToken,
            listOf(1L, 2L, 2L, 1L),
        )

        val quantities = listOf(10L, 5L, 4L, 3L)

        collection.prepackItems.forEachIndexed { index, item ->

            eventBus.simulatePublish(
                AvailableInventoryChangeEvent(
                    brandToken = brand.token,
                    productToken = item.productToken,
                    productOptionToken = item.productOptionToken,
                    version = 0L,
                    availableQuantity = InventoryQuantity.Quantity(quantities.elementAt(index)),
                    updatedAt = clock.currentDateTime(),
                ),
            )
        }

        testSetupHelper.createBrandPromo(promoPrepackProduct.token, discountBps = 30_00L)

        val retailerUser = retailerUserTesterFactory.create()

        val discoverProductTiles = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(
                    testSetupHelper.getLayoutProduct(prepackProduct),
                    testSetupHelper.getLayoutProduct(promoPrepackProduct),
                ),
                brand = brand,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            )
        }.products.values.single()

        val evaluateProductTiles = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(
                    testSetupHelper.getLayoutProduct(prepackProduct),
                    testSetupHelper.getLayoutProduct(promoPrepackProduct),
                ),
                brand = brand,
                renderingConfig = LegacyRenderingConfig.EVALUATE,
            )
        }.products.values.single()

        fun validatePrePackProductTiles(productTile: ProductTileData) {
            with(productTile) {
                assertThat(minOptionRetailPrice).isEqualToUSD(40_00L)
                assertThat(minOptionWholesalePrice).isEqualToUSD(20_00L)
                assertThat(minOptionWholesalePromoPrice).isNull()
                assertThat(availabilityInfo).isEqualTo("Only 2 left")

                val quickAddOption = quickAdd?.quickAddOption!!
                assertThat(quickAddOption.optionToken).isEqualTo(collection.token.id)
                assertThat(quickAddOption.optionUnitMultiplier).isEqualTo(1)
                assertThat(quickAddOption.optionMinOrderQuantity).isEqualTo(1)
                assertThat(quickAddOption.optionAvailableUnits).isEqualTo(2L) // don't have enough M to sell 3 packs
            }
        }

        fun validatePromoPrePackProductTiles(productTile: ProductTileData) {
            with(productTile) {
                assertThat(minOptionRetailPrice).isEqualToUSD(40_00L)
                assertThat(availabilityInfo).isNull()
                val quickAddOption = quickAdd?.quickAddOption!!
                assertThat(quickAddOption.optionToken).isEqualTo(promoCollection.token.id)
                assertThat(quickAddOption.optionUnitMultiplier).isEqualTo(1)
                assertThat(quickAddOption.optionMinOrderQuantity).isEqualTo(1)
                assertThat(quickAddOption.optionAvailableUnits).isNull()
            }
        }

        val prepackDiscoverProductTile = discoverProductTiles.single { it.product!!.token == prepackProduct.token.id }
        val prepackEvaluateProductTile = evaluateProductTiles.single { it.product!!.token == prepackProduct.token.id }
        validatePrePackProductTiles(prepackDiscoverProductTile)
        validatePrePackProductTiles(prepackEvaluateProductTile)

        assertThat(prepackDiscoverProductTile.caseSizeText).isNull()
        assertThat(prepackEvaluateProductTile.caseSizeText).isEqualTo("Pre-packs available")

        val promoPrepackDiscoverProductTile = discoverProductTiles.single { it.product!!.token == promoPrepackProduct.token.id }
        val promoPrepackEvaluateProductTile = evaluateProductTiles.single { it.product!!.token == promoPrepackProduct.token.id }

        validatePromoPrePackProductTiles(promoPrepackDiscoverProductTile)
        validatePromoPrePackProductTiles(promoPrepackEvaluateProductTile)

        assertThat(promoPrepackDiscoverProductTile.caseSizeText).isNull()
        assertThat(promoPrepackEvaluateProductTile.caseSizeText).isEqualTo("Pre-packs available")
    }

    @Test
    fun `picks the bestImage and images`() {
        val anonymousUserTester = anonymousUserTesterFactory.create()
        val heroImage = testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/hero_image", type = Image.Type.HERO)
        val productImage = testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/product_image", type = Image.Type.PRODUCT)
        val packagingImage = testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/packaging_image", type = Image.Type.PACKAGING)
        val lifeStyleImage = testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/lifeStyle_image", type = Image.Type.LIFESTYLE)
        val otherImage1 = testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/other_image_1")
        val otherImage2 = testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/other_image_2")
        val otherImage3 = testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/other_image_3")

        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            images = listOf(
                productImage,
                otherImage1,
                otherImage2,
                otherImage3,
                lifeStyleImage,
            ),
        )

        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            prices = listOf(buildUSD(10, 20), buildEUR(8, 10), buildGBP(7, 10)),
            images = listOf(
                productImage,
                otherImage1,
                otherImage2,
                otherImage3,
                lifeStyleImage,
                packagingImage,
                heroImage,
            ),
        )

        val productTile = anonymousUserTester.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = brand,
            ).products.values.single().single()
        }

        with(productTile) {
            assertThat(bestImage?.url).isEqualTo(productImage.url)
            assertThat(images).hasSize(5)
            // Product images come first (sorted by type), then option images
            // Product images: productImage (PRODUCT), lifeStyleImage (LIFESTYLE), otherImage1/2/3 (no type)
            // Only 5 images are returned, so we get all product images
            assertThat(images.map { it.url }.take(2)).isEqualTo(
                listOf(
                    productImage,
                    lifeStyleImage,
                ).map { it.url },
            )
            // The remaining 3 images are the otherImages (no type, sorted by sequence/token)
            assertThat(images.drop(2).map { it.url }).containsExactlyInAnyOrderElementsOf(
                listOf(
                    otherImage1,
                    otherImage2,
                    otherImage3,
                ).map { it.url },
            )
        }
    }

    @Test
    fun `returns the right number of images`() {
        val retailerUser = retailerUserTesterFactory.create()

        // Total number of images will be 16
        val imagesInProducts = (1..8).map {
            testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/product_image_$it", type = Image.Type.PRODUCT)
        }
        val imagesInProductsOptions = (1..8).map {
            testSetupHelper.createImage(imagePath = "$FASTLY_CDN_BASE_URL/product_option_image_$it")
        }

        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
            images = imagesInProducts,
        )

        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            images = imagesInProductsOptions,
        )

        val productTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = brand,
            ).products.values.single().single()
        }

        assertThat(productTile.images).hasSize(5)
    }

    @Test
    fun `assembles quick add`() {
        val localeKeys = listOf(ENGLISH, FRENCH, GERMAN)

        for (localeKey in localeKeys) {
            val retailerUser = retailerUserTesterFactory.create(language = localeKey.language)

            val productTile = retailerUser.inSession {
                toProductTileDataWithBrands(
                    layoutProducts = listOf(testSetupHelper.getLayoutProduct(beverageProduct)),
                    brand = brand,
                ).products.values.single().single()
            }

            assertThat(productTile.quickAdd?.quickAddText).isEqualTo(stringTranslator.get(localeKey, "quick_add.cases"))
        }
    }

    @Test
    fun `quick add options are not sent for open sizing products with one option`() {
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
        )

        createSizeVariations(product, brand)

        val retailer = retailerUserTesterFactory.create()
        val productTile = retailer.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = brand,
            ).products.values.single().single()
        }

        with(productTile.quickAdd!!) {
            assertThat(quickAddOption).isNull()
            assertThat(quickAddText).isEqualTo("Choose Options")
            assertThat(mobileQuickAddText).isEqualTo("More options")
        }
    }

    @Test
    fun `assembles minimums for logged in users`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
        )

        listOf("blue", "black", "green", "white", "yellow").mapIndexed { index, color ->
            testSetupHelper.createProductOption(
                productToken = product.token,
                brandCode = "$color-code",
                variations = mapOf("color" to color),
                brandToken = brand.token,
                prices = listOf(
                    Price(
                        geoConstraint = GeoConstraint(country = USA.iso3166alpha3),
                        wholesalePrice = moneyOf(5_00L * (index + 1), CurrencyUnit.USD),
                        retailPrice = moneyOf(5_00L * 2 * (index + 1), CurrencyUnit.USD),
                    ),
                ),
            )
        }

        val productTile = retailerUserTester.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = brand,
            ).products.values.single().single()
        }

        with(productTile) {
            assertThat(minOptionWholesalePrice?.amountCents).isEqualTo(5_00)
            assertThat(minOptionWholesalePrice?.currency).isEqualTo("USD")
            assertThat(minOptionRetailPrice?.amountCents).isEqualTo(10_00)
            assertThat(minOptionRetailPrice?.currency).isEqualTo("USD")
            assertThat(minOptionBrandCode).isEqualTo("blue-code")
        }
    }

    @Test
    fun `hasActiveBrandPromo is false when brandPromoCollection is null`() {
        val retailerUser = retailerUserTesterFactory.create()

        val productTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(beverageProduct)),
                brand = brand,
            ).products.values.single().single()
        }

        with(productTile) {
            assertThat(hasActiveBrandPromo).isFalse()
            assertThat(brandPromoText).isNull()
        }
    }

    @Test
    fun `open sizing products have appropriate case-size text and quick-add`() {
        val retailerUser = retailerUserTesterFactory.create()
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
        )

        val discoverProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = brand,
                renderingConfig = LegacyRenderingConfig.DISCOVER,
            ).products.values.single().single()
        }

        val evaluateProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = brand,
                renderingConfig = LegacyRenderingConfig.EVALUATE,
            ).products.values.single().single()
        }

        fun validateProductTile(productTile: ProductTileData) {
            with(productTile) {
                assertThat(product.perStyleMinOrderQuantity).isEqualTo(3L)
                assertThat(quickAdd?.quickAddText).isEqualTo("Choose Options")
                assertThat(quickAdd?.mobileQuickAddText).isEqualTo("More options")
            }
        }
        validateProductTile(discoverProductTile)
        validateProductTile(evaluateProductTile)
        assertThat(discoverProductTile.caseSizeText).isNull()
        assertThat(evaluateProductTile.caseSizeText).isEqualTo("Min qty 3")
    }

    @Test
    fun `handles preorderable product`() {
        // Otherwise retailer must be verified to see preorderable products
        serviceEventFixture.createShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
        )

        val preorderProduct = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Preorder Product",
            preorderable = true,
            taxonomyType = "Arm Band",
        )

        val retailerUserTester = retailerUserTesterFactory.create()

        val productTile = retailerUserTester.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(preorderProduct)),
                brand = brand,
            ).products.values.single().single()
        }

        assertThat(productTile.product!!.preorderable).isTrue()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `handles product option preorderability`() {
        // Otherwise retailer must be verified to see preorderable products
        serviceEventFixture.createShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
        )
        testSetupHelper.updateBrand(brand.token) {
            it.copy(primaryCategory = Brand.PrimaryCategory.WOMENS_APPAREL)
        }
        val retailerUser = retailerUserTesterFactory.create()

        val preorderProduct = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Preorder Product",
            createProductOption = true,
            taxonomyType = "Arm Band",
        )
        testSetupHelper.createProductOption(
            productToken = preorderProduct.token,
            brandToken = brand.token,
            variations = mapOf("color" to "blue"),
        )
        testSetupHelper.createProductOption(
            productToken = preorderProduct.token,
            brandToken = brand.token,
            variations = mapOf("color" to "green"),
        )
        val preorderOption = testSetupHelper.createProductOption(
            productToken = preorderProduct.token,
            brandToken = brand.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(100),
            expectedShipWindowDays = 10,
            variations = mapOf("color" to "red"),
        )

        val preorderableProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(preorderProduct)),
                brand = brand,
            ).products.values.single().single()
        }
        assertThat(preorderableProductTile.product!!.preorderable).isTrue()

        testSetupHelper.updateProductOption(preorderOption.token) {
            it.copy(orderabilityType = ProductOption.OrderabilityType.IMMEDIATE)
        }

        val nonPreorderableProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(preorderProduct)),
                brand = brand,
            ).products.values.single().single()
        }
        assertThat(nonPreorderableProductTile.product!!.preorderable).isFalse()
    }

    @Test
    fun `handles non preorderable products with paused preorderable options`() {
        // Otherwise retailer must be verified to see preorderable products
        serviceEventFixture.createShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
        )
        testSetupHelper.updateBrand(brand.token) {
            it.copy(primaryCategory = Brand.PrimaryCategory.WOMENS_APPAREL)
        }

        val retailerUser = retailerUserTesterFactory.create()

        val preorderProduct = testSetupHelper.createProductForBrand(
            brand.token,
            name = "Preorder Product",
            createProductOption = true,
            taxonomyType = "Arm Band",
        )
        testSetupHelper.createProductOption(
            productToken = preorderProduct.token,
            brandToken = brand.token,
            variations = mapOf("color" to "blue"),
        )
        testSetupHelper.createProductOption(
            productToken = preorderProduct.token,
            brandToken = brand.token,
            variations = mapOf("color" to "green"),
        )
        val preorderOption = testSetupHelper.createProductOption(
            productToken = preorderProduct.token,
            brandToken = brand.token,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = clock.currentDateTime().plusDays(100),
            expectedShipWindowDays = 10,
            variations = mapOf("color" to "red"),
        )

        testSetupHelper.updateProductOption(preorderOption.token) {
            it.copy(state = Product.State.SALES_PAUSED)
        }

        val preorderableProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(preorderProduct)),
                brand = brand,
            ).products.values.single().single()
        }
        assertThat(preorderableProductTile.product!!.preorderable).isFalse()
    }

    @Test
    fun `show the lowest pricing in the retailer's currency`() {
        val canRetailer = retailerUserTesterFactory.create(
            language = ENGLISH.language,
            country = Country.CAN,
            currency = CAD.toJodaCurrencyUnit(),
        )

        // lowest CAD wholesale price is $13 (currency converted USD for M)
        // lowest CAD retail price is $30 (direct brand specified price for S)
        val product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            prices = listOf(
                buildUSD(wholesale = 10, retail = 25),
                buildCAD(wholesale = 15, retail = 30),
            ),
            variations = mapOf("size" to "s"),
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            prices = listOf(
                buildUSD(wholesale = 10, retail = 25),
                // CAD will use exchange rate of 1.3, so it is $13 retail and $32.50 wholesale
            ),
            variations = mapOf("size" to "m"),
        )

        val productTile = canRetailer.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = brand,
            ).products.values.single().single()
        }

        with(productTile) {
            assertThat(minOptionRetailPrice).isEqualToCAD(30_00)
            assertThat(minOptionWholesalePrice).isEqualToCAD(13_00)
        }
    }

    @Test
    fun `handles brand rating data`() {
        val retailerUser = retailerUserTesterFactory.create()
        val anonymousUser = anonymousUserTesterFactory.create()

        testSetupHelper.createBrandReviewSummary(brand.token, totalReviews = 10, overallRating = 4.3f)

        assertThat(
            retailerUser.inSession {
                toProductTileDataWithBrands(
                    layoutProducts = listOf(testSetupHelper.getLayoutProduct(beverageProduct)),
                    brand = brand,
                ).products.values.single().single()
            }.product!!.avgBrandReviewRating,
        ).isEqualTo("4.3")

        assertThat(
            anonymousUser.inSession {
                toProductTileDataWithBrands(
                    layoutProducts = listOf(testSetupHelper.getLayoutProduct(beverageProduct)),
                    brand = brand,
                ).products.values.single().single()
            }.product!!.avgBrandReviewRating,
        ).isEqualTo("4.3")
    }

    @Test
    fun `assemble product promo prices and drop them for logged out users`() {
        val retailerUser = retailerUserTesterFactory.create()
        val candleBrand = testSetupHelper.createBrand(name = "Faire's Candles", initialProductCount = 0)

        val product = testSetupHelper.createProductForBrand(
            candleBrand.token,
            name = "Aromatic candle",
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(buildUSD(50, 100)),
            brandToken = product.brandToken,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(buildUSD(10, 100)),
            brandToken = product.brandToken,
        )

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = candleBrand.token,
            discountBps = 90_00L,
        )

        val loggedInProductTile = retailerUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = candleBrand,
            ).products.values.single().single()
        }

        assertThat(loggedInProductTile.minOptionWholesalePrice).isEqualToUSD(10_00L)
        with(loggedInProductTile.minOptionWholesalePromoPrice!!) {
            assertThat(discountBps).isEqualTo(90_00L)
            assertThat(discountedItemPrice).isEqualTo(moneyOf(1_00L, CurrencyUnit.USD))
            assertThat(discountAmount).isEqualTo(moneyOf(9_00L, CurrencyUnit.USD))
            assertThat(originalItemPrice).isEqualTo(moneyOf(10_00L, CurrencyUnit.USD))
        }

        val anonymousUser = anonymousUserTesterFactory.create()
        // verify we get no promo prices
        val loggedOutResponse = anonymousUser.inSession {
            toProductTileDataWithBrands(
                layoutProducts = listOf(testSetupHelper.getLayoutProduct(product)),
                brand = candleBrand,
            ).products.values.single().single()
        }

        with(loggedOutResponse) {
            assertThat(minOptionWholesalePrice).isNull()
            assertThat(minOptionWholesalePromoPrice).isNull()
        }
    }

    abstract fun toProductTileDataWithBrands(
        layoutProducts: List<LayoutProduct>,
        brand: BrandEvent,
        renderingConfig: LegacyRenderingConfig = LegacyRenderingConfig.EVALUATE,
    ): ProductTileDataWithBrands

    private fun createSizeVariations(
        product: ProductEvent,
        brand: BrandEvent,
    ) {
        serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            ProductVariationMapEvent.Entry(
                name = "size",
                type = ProductVariationType.SIZE,
                values = listOf(
                    ProductVariationMapEvent.Value(
                        value = "S",
                        orderIndex = 0,
                        images = listOf(),
                    ),
                    ProductVariationMapEvent.Value(
                        value = "M",
                        orderIndex = 1,
                        images = listOf(),
                    ),
                ),
            ),
        )
    }

    companion object {
        internal fun buildCAD(wholesale: Long, retail: Long): Price {
            return Price(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.CAN),
                wholesalePrice = moneyOf(wholesale * 100, CAD),
                retailPrice = moneyOf(retail * 100, CAD),
            )
        }

        internal fun buildUSD(wholesale: Long, retail: Long): Price {
            return Price(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                wholesalePrice = moneyOf(wholesale * 100, CurrencyUnit.USD),
                retailPrice = moneyOf(retail * 100, CurrencyUnit.USD),
            )
        }

        internal fun buildEUR(wholesale: Long, retail: Long): Price {
            return Price(
                geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                wholesalePrice = moneyOf(wholesale * 100, CurrencyUnit.EUR),
                retailPrice = moneyOf(retail * 100, CurrencyUnit.EUR),
            )
        }

        internal fun buildGBP(wholesale: Long, retail: Long): Price {
            return Price(
                geoConstraint = GeoConstraint(country = ISO3166Alpha3.GBR),
                wholesalePrice = moneyOf(wholesale * 100, CurrencyUnit.GBP),
                retailPrice = moneyOf(retail * 100, CurrencyUnit.GBP),
            )
        }
    }
}
