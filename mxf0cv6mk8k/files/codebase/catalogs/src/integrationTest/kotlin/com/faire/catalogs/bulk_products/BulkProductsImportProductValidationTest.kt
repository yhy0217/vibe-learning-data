package com.faire.catalogs.bulk_products

import com.faire.address.Country
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MADE_IN_COUNTRY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PREORDERABLE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.REDUCED_TAX_RATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SKU
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.WIDTH
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.findPrice
import com.faire.product.ProductBuilder
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED_DRAFT
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_UPDATED
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Date

private const val BLANKET = "Blanket"
private const val BOMBER_JACKET = "Bomber Jacket - Women's"
private const val FITNESS_SHORTS = "Fitness Short/Pant - Women's"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsImportProductValidationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(BLANKET)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `an illegal reduced tax rate fails the row`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val gbrBrandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser { setBasedIn(Country.GBR) }

        val result = bulkImportRunResults.submit(
            gbrBrandUser,
            listOf(
                mapOf(
                    STATUS_V2 to "Published",
                    PRODUCT_NAME to "Thalia Sweater",
                    PRODUCT_TYPE to BLANKET,
                    PRODUCT_DESCRIPTION to "Soft sweater",
                    USD_PRICE_WHOLESALE to "88.00",
                    USD_PRICE_RETAIL to "150.00",
                    CASE_QUANTITY to "6",
                    MINIMUM_ORDER_QUANTITY to "12",
                    MIN_ORDER_QUANTITY_TYPE to "Case Pack",
                    PRODUCT_IMAGES to "sweater.jpg",
                    REDUCED_TAX_RATE to "12%",
                ),
            ),
            imageNames = listOf("sweater.jpg"),
        )

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(
                "Thalia Sweater" to listOf(
                    "“12%” isn’t one of the options for Reduced rate of VAT. " +
                        "Choose a value from the dropdown, or copy one from the Data Options tab.",
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `options can be multi-valued`() {
        val productValues = mapOf(
            STATUS_V2 to "Draft",
            PRODUCT_NAME to "Invisibility Cloak",
            PRODUCT_TYPE to BLANKET,
            OPTION_1_NAME to "Size|Multiple",
            OPTION_1_VALUE to "S, M, Giant,",
            OPTION_2_NAME to "Color|Multiple",
            OPTION_2_VALUE to "white,gray",
            OPTION_3_NAME to "Material|Multiple",
            OPTION_3_VALUE to "Silk, Wool",
            USD_PRICE_WHOLESALE to "$24.00",
            USD_PRICE_RETAIL to "$72.00",
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 18,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )
        val splitSizeOptionRow = productValues + mapOf(
            OPTION_1_VALUE to "Giant-er, Giant-est",
            OPTION_2_NAME to "Color | multiple ",
            OPTION_2_VALUE to "black, brown",
            OPTION_3_NAME to "Material",
            OPTION_3_VALUE to "Silk",
            USD_PRICE_WHOLESALE to "$48.00",
            USD_PRICE_RETAIL to "$134.00",
        )

        val options = submit(listOf(productValues, splitSizeOptionRow)).product("Invisibility Cloak").options

        assertThat(options.filter { it.usaPrices() == UsaPrices(24_00L, 72_00L) }.map { it.variationMap() })
            .containsExactlyInAnyOrderElementsOf(
                variationCombinations(
                    sizes = listOf("S", "M", "Giant"),
                    colors = listOf("white", "gray"),
                    materials = listOf("Silk", "Wool"),
                ),
            )
        assertThat(options.filter { it.usaPrices() == UsaPrices(48_00L, 134_00L) }.map { it.variationMap() })
            .containsExactlyInAnyOrderElementsOf(
                variationCombinations(
                    sizes = listOf("Giant-er", "Giant-est"),
                    colors = listOf("black", "brown"),
                    materials = listOf("Silk"),
                ),
            )
    }

    @Test
    @RunJobs
    fun `import product with 0 variants`() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(BOMBER_JACKET)
        val productValues = mapOf(
            STATUS_V2 to "Published",
            SKU to "AA32756",
            PRODUCT_NAME to "Thalia Sweater",
            PRODUCT_TYPE to BOMBER_JACKET,
            PRODUCT_DESCRIPTION to "Soft sweater",
            USD_PRICE_WHOLESALE to "$88.00",
            USD_PRICE_RETAIL to "$150.00",
            CASE_QUANTITY to "6",
            MINIMUM_ORDER_QUANTITY to "12",
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            MADE_IN_COUNTRY to "United States",
            PRODUCT_IMAGES to "jeans1.jpg jeans.2 Jeans_3.JPG jeans_4.png",
        )

        val result = submit(
            rows = listOf(productValues),
            imageNames = listOf("jeans1.jpg", "jeans.2.jpg", "jeans_3.jpg", "jeans_4.jpg"),
        )

        result.assertOverview(productsCreatedCount = 1L)
        assertThat(result.successActions("Thalia Sweater")).isNotEmpty().containsOnly(ENTITY_CREATED)
        with(result.product("Thalia Sweater")) {
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(taxonomyType!!.name).isEqualTo(BOMBER_JACKET)
            assertThat(description).isEqualTo("Soft sweater")
            assertThat(unitMultiplier).isEqualTo(6L)
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(madeInCountry).isEqualTo("USA")
            assertThat(orderByDate).isNull()
            assertThat(images).hasSize(4)
            val option = options.single()
            assertThat(option.brandCode).isEqualTo("AA32756")
            assertThat(option.usaPrices()).isEqualTo(UsaPrices(88_00L, 150_00L))
            assertThat(option.findPrice(USA)!!.wholesalePrice!!.currency).isEqualTo("USD")
            assertThat(option.images).isEmpty()
            assertThat(option.orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(option.expectedShipDate).isNull()
            assertThat(option.expectedShipWindowDays).isNull()
        }
    }

    @Test
    @RunJobs
    fun `import product with 1 variant`() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(FITNESS_SHORTS)
        val productValues = mapOf(
            STATUS_V2 to "Published",
            PRODUCT_NAME to "Athletic Fit Jeans",
            PRODUCT_TYPE to FITNESS_SHORTS,
            PRODUCT_DESCRIPTION to "The women's denim jeans has high rise and slim fit leg, perfect for any occasion",
            OPTION_1_NAME to "Size",
            USD_PRICE_WHOLESALE to "$15.00",
            USD_PRICE_RETAIL to "$30.00",
            CASE_QUANTITY to 6.0,
            MINIMUM_ORDER_QUANTITY to 12.0,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            MADE_IN_COUNTRY to "China",
            PREORDERABLE to "Yes",
            SHIP_BY_START_DATE to Date(DateTime(2016, 12, 24, 0, 0, UTC).millis),
            SHIP_BY_END_DATE to Date(DateTime(2016, 12, 29, 0, 0, UTC).millis),
            ORDER_BY_DATE to Date(DateTime(2016, 12, 20, 0, 0, UTC).millis),
            PRODUCT_IMAGES to "jeans1.jpg",
        )
        val rows = listOf("S", "M", "L").map { size ->
            productValues + mapOf(SKU to "AA32756-BLU-$size", OPTION_1_VALUE to size)
        }

        val result = submit(rows = rows, imageNames = listOf("jeans1.jpg"))

        result.assertOverview(productsCreatedCount = 1L)
        assertThat(result.successActions("Athletic Fit Jeans")).isNotEmpty().containsOnly(ENTITY_CREATED)
        with(result.product("Athletic Fit Jeans")) {
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(taxonomyType!!.name).isEqualTo(FITNESS_SHORTS)
            assertThat(unitMultiplier).isEqualTo(6L)
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(madeInCountry).isEqualTo("CHN")
            assertThat(images).hasSize(1)
            assertThat(options.map { it.brandCode })
                .containsExactlyInAnyOrder("AA32756-BLU-S", "AA32756-BLU-M", "AA32756-BLU-L")
            assertThat(options).allSatisfy { option ->
                assertThat(option.usaPrices()).isEqualTo(UsaPrices(15_00L, 30_00L))
                assertThat(option.expectedShipDate).isEqualTo(DateTime(2016, 12, 24, 12, 59, 59, UTC).millis)
                assertThat(option.expectedShipWindowDays).isEqualTo(5L)
                assertThat(option.stopSellingAt).isEqualTo(DateTime(2016, 12, 20, 12, 59, 59, UTC).millis)
                assertThat(option.orderabilityType).isEqualTo(PREORDER)
                assertThat(option.images).isEmpty()
            }
        }
    }

    @Test
    @RunJobs
    fun `import product with 2 variants`() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(FITNESS_SHORTS)
        val productValues = mapOf(
            STATUS_V2 to "Published",
            PRODUCT_NAME to "Skinny Fit Jeans",
            PRODUCT_TYPE to FITNESS_SHORTS,
            PRODUCT_DESCRIPTION to "The women's denim jeans has high rise and slim fit leg, perfect for any occasion",
            OPTION_1_NAME to "Size",
            OPTION_2_NAME to "Color",
            USD_PRICE_RETAIL to 78.0,
            CASE_QUANTITY to 3.0,
            MINIMUM_ORDER_QUANTITY to 12.0,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            MADE_IN_COUNTRY to "Spain",
            PRODUCT_IMAGES to "jeans1.jpg",
        )
        val variants = listOf(
            SkuVariant(sku = "AA32758-BLU-S", size = "S", color = "Blue", wholesale = "20"),
            SkuVariant(sku = "AA32758-BLU-M", size = "M", color = "Blue", wholesale = "30"),
            SkuVariant(sku = "AA32758-BLU-L", size = "L", color = "Blue", wholesale = "40"),
            SkuVariant(sku = "AA32758-BLK-S", size = "S", color = "Black", wholesale = "25"),
            SkuVariant(sku = "AA32758-BLK-M", size = "M", color = "Black", wholesale = "35"),
            SkuVariant(sku = "AA32758-BLK-L", size = "L", color = "Black", wholesale = "45"),
        )
        val rows = variants.map { variant ->
            productValues + mapOf(
                SKU to variant.sku,
                OPTION_1_VALUE to variant.size,
                OPTION_2_VALUE to variant.color,
                USD_PRICE_WHOLESALE to variant.wholesale,
            )
        }

        val result = submit(rows = rows, imageNames = listOf("jeans1.jpg"))

        result.assertOverview(productsCreatedCount = 1L)
        assertThat(result.successActions("Skinny Fit Jeans")).isNotEmpty().containsOnly(ENTITY_CREATED)
        with(result.product("Skinny Fit Jeans")) {
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(taxonomyType!!.name).isEqualTo(FITNESS_SHORTS)
            assertThat(unitMultiplier).isEqualTo(3L)
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(madeInCountry).isEqualTo("ESP")
            assertThat(images).hasSize(1)
            assertThat(options.associate { it.brandCode to it.usaPrices() }).isEqualTo(
                mapOf(
                    "AA32758-BLU-S" to UsaPrices(20_00L, 78_00L),
                    "AA32758-BLU-M" to UsaPrices(30_00L, 78_00L),
                    "AA32758-BLU-L" to UsaPrices(40_00L, 78_00L),
                    "AA32758-BLK-S" to UsaPrices(25_00L, 78_00L),
                    "AA32758-BLK-M" to UsaPrices(35_00L, 78_00L),
                    "AA32758-BLK-L" to UsaPrices(45_00L, 78_00L),
                ),
            )
            assertThat(options).allSatisfy { assertThat(it.images).isEmpty() }
        }
    }

    @Test
    @RunJobs
    fun `import product with 3 variants`() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(FITNESS_SHORTS)
        val productValues = mapOf(
            STATUS_V2 to "Published",
            PRODUCT_NAME to "Leggings",
            PRODUCT_TYPE to FITNESS_SHORTS,
            PRODUCT_DESCRIPTION to "Leggings",
            OPTION_1_NAME to "Size",
            OPTION_2_NAME to "Color",
            OPTION_3_NAME to "Ink color",
            USD_PRICE_WHOLESALE to "$88.00",
            USD_PRICE_RETAIL to "$168.00",
            CASE_QUANTITY to 6.0,
            MINIMUM_ORDER_QUANTITY to 12.0,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
            PRODUCT_IMAGES to "leggings.jpg",
        )
        val rows = listOf("white", "gray").flatMap { color ->
            listOf("rose gold", "silver", "gold").flatMap { inkColor ->
                listOf("S", "L").map { size ->
                    productValues + mapOf(OPTION_1_VALUE to size, OPTION_2_VALUE to color, OPTION_3_VALUE to inkColor)
                }
            }
        }

        val result = submit(rows = rows, imageNames = listOf("leggings.jpg"))

        result.assertOverview(productsCreatedCount = 1L)
        assertThat(result.successActions("Leggings")).isNotEmpty().containsOnly(ENTITY_CREATED)
        with(result.product("Leggings").options) {
            assertThat(this).hasSize(12)
            assertThat(this).allSatisfy { option ->
                assertThat(option.usaPrices()).isEqualTo(UsaPrices(88_00L, 168_00L))
                assertThat(option.findPrice(USA)!!.wholesalePrice!!.currency).isEqualTo("USD")
                assertThat(option.findPrice(USA)!!.retailPrice!!.currency).isEqualTo("USD")
            }
        }
    }

    @Test
    @RunJobs
    fun `invalid product token logs error`() {
        val anotherBrandProduct = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .build(brandBuilderProvider.get().build())
        val unknownTokenOption = mapOf(
            STATUS_V2 to "Draft",
            PRODUCT_NAME to "Test Product",
            PRODUCT_TOKEN to "random",
            PRODUCT_TYPE to BLANKET,
            OPTION_1_NAME to "Test",
            OPTION_1_VALUE to "1",
        )

        val result = submit(
            listOf(
                unknownTokenOption,
                unknownTokenOption + (OPTION_1_VALUE to "2"),
                mapOf(STATUS_V2 to "Draft", PRODUCT_NAME to "Test Product 2", PRODUCT_TYPE to BLANKET),
                unknownTokenOption +
                    mapOf(PRODUCT_NAME to "Test Product 3", PRODUCT_TOKEN to anotherBrandProduct.token!!),
            ),
        )

        result.assertOverview(
            productsWithErrorsCount = 2L,
            productsDraftCreatedCount = 1L,
            productsWithWarningsCount = 1L,
        )
        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(
                "Test Product" to List(2) {
                    "We couldn’t find a product with the token random in your shop. Copy the token again from a new export, or clear " +
                        "it to create a new product."
                },
                "Test Product 3" to listOf(
                    "The token ${anotherBrandProduct.token} belongs to a product in another Faire shop. Check that you’re uploading " +
                        "to the right shop, or clear the token to create a new product.",
                ),
            ),
        )
        assertThat(result.productsByName.keys).containsExactly("Test Product 2")
    }

    @Test
    @RunJobs
    fun `products exceeding the maximum number of options or prepacks are not imported`() {
        settingsMutator.writeSingleValue(BRAND_BULK_PRODUCTS_EDIT_MAX_PRODUCT_OPTIONS, 2L)
        val commonProductValues = mapOf(
            STATUS_V2 to "Draft",
            PRODUCT_NAME to "Beskar Armor",
            PRODUCT_TYPE to BLANKET,
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 18,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )
        val successfulProductValues = mapOf(
            STATUS_V2 to "Draft",
            PRODUCT_NAME to "Baby Yoda Robe",
            PRODUCT_TYPE to BLANKET,
            CASE_QUANTITY to "1",
            MINIMUM_ORDER_QUANTITY to "1",
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )

        val result = submit(
            listOf(
                commonProductValues + mapOf(OPTION_1_NAME to "Size|Multiple", OPTION_1_VALUE to "S, M"),
                commonProductValues + mapOf(OPTION_1_NAME to "Size|Prepack", OPTION_1_VALUE to "2-2;L-XL"),
                successfulProductValues,
            ),
        )

        result.assertOverview(
            productsWithErrorsCount = 1L,
            productsDraftCreatedCount = 1L,
            productsWithWarningsCount = 1L,
        )
        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(
                "Beskar Armor" to List(2) {
                    "This product has more than 2 options. Split it into separate products with 2 options or fewer each."
                },
            ),
        )
    }

    @Test
    @RunJobs
    fun `row with a product token that doesn't exist logs an error`() {
        val token = Token.generate<PRODUCT>().id
        val productValues = mapOf(
            PRODUCT_NAME to "Thor Cape",
            PRODUCT_TOKEN to token,
            STATUS_V2 to "Published",
            PRODUCT_TYPE to BLANKET,
            PRODUCT_DESCRIPTION to "Some Description",
            OPTION_IMAGE to "red.jpg",
            USD_PRICE_WHOLESALE to 10,
            USD_PRICE_RETAIL to 19.99,
            OPTION_1_NAME to "Size",
            OPTION_1_VALUE to "S",
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 18,
        )

        val result = submit(rows = listOf(productValues), imageNames = listOf("red.jpg"))

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.englishMessagesByProductName())
            .isEqualTo(
                mapOf(
                    "Thor Cape" to listOf(
                        "We couldn’t find a product with the token $token in your shop. Copy the token again from a new export, or " +
                            "clear it to create a new product.",
                    ),
                ),
            )
    }

    @Test
    @RunJobs
    fun `preorderable products are treated as being different`() {
        val result = submit(
            listOf(
                mapOf(
                    PRODUCT_NAME to "Thor Cape (preorder)",
                    STATUS_V2 to "Draft",
                    PRODUCT_TYPE to BLANKET,
                    PREORDERABLE to "Yes",
                ),
                mapOf(PRODUCT_NAME to "Thor Cape", STATUS_V2 to "Draft", PRODUCT_TYPE to BLANKET, PREORDERABLE to "No"),
            ),
        )

        result.assertOverview(productsDraftCreatedCount = 2L, productsWithWarningsCount = 2L)
        assertThat(result.successActions("Thor Cape")).isNotEmpty().containsOnly(ENTITY_CREATED_DRAFT)
        with(result.product("Thor Cape")) {
            assertThat(lifecycleState).isEqualTo(DRAFT)
            assertThat(options.single().orderabilityType).isEqualTo(IMMEDIATE)
        }
        with(result.product("Thor Cape (preorder)")) {
            assertThat(lifecycleState).isEqualTo(DRAFT)
            assertThat(options.single().orderabilityType).isEqualTo(PREORDER)
        }
    }

    @Test
    @RunJobs
    fun `dimension column ranges are respected`() {
        val result = submit(
            listOf(
                mapOf(
                    PRODUCT_NAME to "Random Capes",
                    STATUS_V2 to "Draft",
                    PRODUCT_TYPE to BLANKET,
                    HEIGHT to 1_000_000.0,
                ),
                mapOf(
                    PRODUCT_NAME to "Not So Random Capes",
                    STATUS_V2 to "Draft",
                    PRODUCT_TYPE to BLANKET,
                    WIDTH to "999999.999901",
                ),
            ),
        )

        result.assertOverview(
            productsDraftCreatedCount = 1L,
            productsWithErrorsCount = 1L,
            productsWithWarningsCount = 1L,
        )
        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(
                "Random Capes" to listOf(
                    "The number in Height (inches) is too high. Enter a number less than 1,000,000.",
                ),
            ),
        )
        assertThat(result.successActions("Not So Random Capes")).isNotEmpty().containsOnly(ENTITY_CREATED_DRAFT)
    }

    @Test
    @RunJobs
    fun `blank product status and option status columns override existing status`() {
        val existingProduct = productBuilderProvider.get()
            .setName("Batman Cape")
            .setLifecycleState(DRAFT)
            .setProductOptions(
                listOf(
                    ProductOption(
                        lifecycleState = UNPUBLISHED,
                        variations = listOf(ProductVariation(name = "Size", value_ = "L")),
                        wholesalePriceCents = 10_00L,
                        retailPriceCents = 19_99L,
                    ),
                ),
            )
            .build(brandUser.brand)
        val productValues = mapOf(
            PRODUCT_NAME to existingProduct.name!!,
            PRODUCT_TOKEN to existingProduct.token!!,
            STATUS_V2 to "",
            PRODUCT_TYPE to BLANKET,
            PRODUCT_DESCRIPTION to "Some Description",
            PRODUCT_IMAGES to "pink.png",
            USD_PRICE_WHOLESALE to 10,
            USD_PRICE_RETAIL to 19.99,
            OPTION_STATUS to "",
            OPTION_1_NAME to "Size",
            OPTION_1_VALUE to "L",
            CASE_QUANTITY to 6,
            MINIMUM_ORDER_QUANTITY to 18,
            MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        )

        val result = submit(rows = listOf(productValues), imageNames = listOf("pink.png"))

        result.assertOverview(productsUpdatedCount = 1L)
        assertThat(result.successActions("Batman Cape")).isNotEmpty().containsOnly(ENTITY_UPDATED)
        with(result.product("Batman Cape")) {
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(options.single().lifecycleState).isEqualTo(PUBLISHED)
        }
    }

    private fun submit(
        rows: List<Map<ProductColumnIdentifier, Any>>,
        imageNames: List<String> = listOf(),
    ): ImportRunResult = bulkImportRunResults.submit(brandUser, rows, imageNames)

    private fun variationCombinations(
        sizes: List<String>,
        colors: List<String>,
        materials: List<String>,
    ): List<Map<String?, String?>> {
        return sizes.flatMap { size ->
            colors.flatMap { color ->
                materials.map { material -> mapOf("Size" to size, "Color" to color, "Material" to material) }
            }
        }
    }

    private fun ProductOption.usaPrices(): UsaPrices {
        val price = findPrice(USA)
        return UsaPrices(
            wholesaleCents = price?.wholesalePrice?.amountCents,
            retailCents = price?.retailPrice?.amountCents,
        )
    }

    private data class UsaPrices(val wholesaleCents: Long?, val retailCents: Long?)

    private data class SkuVariant(val sku: String, val size: String, val color: String, val wholesale: String)
}
