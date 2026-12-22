package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_2_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_3_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.findPrice
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductCollection
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.protos.notForIndividualSaleEqualTo
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FITNESS_SHORTS = "Fitness Short/Pant - Women's"
private const val IMAGE_NAME = "legging_1.jpg"
private const val MATTE_LEGGINGS = "Matte Leggings"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsPrePacksImportTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    private lateinit var brandUser: BrandUserTester

    private val baseProductFields = mapOf(
        STATUS_V2 to "Published",
        PRODUCT_NAME to MATTE_LEGGINGS,
        PRODUCT_TYPE to FITNESS_SHORTS,
        PRODUCT_DESCRIPTION to "Leggings",
        CASE_QUANTITY to 6,
        MINIMUM_ORDER_QUANTITY to 12,
        MIN_ORDER_QUANTITY_TYPE to "Case Pack",
        USD_PRICE_WHOLESALE to 36,
        USD_PRICE_RETAIL to 65,
        PRODUCT_IMAGES to IMAGE_NAME,
    )

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(FITNESS_SHORTS)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `same option cannot be part of two pack rows with different prices`() {
        val usdMismatch = submit(
            listOf(
                baseProductFields + sandPack("1-2-2-1; XS-S-M-L"),
                baseProductFields + sandPack("1-2-2-1; S-M-L-XL") +
                    mapOf(USD_PRICE_WHOLESALE to 50, USD_PRICE_RETAIL to 60),
            ),
        )
        val gbpMismatch = submit(
            listOf(
                baseProductFields + sandPack("1-1; S-M") + mapOf(GBP_PRICE_WHOLESALE to 50, GBP_PRICE_RETAIL to 60),
                baseProductFields + sandPack("1-1; M-L") + mapOf(GBP_PRICE_WHOLESALE to 51, GBP_PRICE_RETAIL to 60),
            ),
        )

        assertThat(usdMismatch.englishMessagesByProductName().getValue(MATTE_LEGGINGS)).isNotEmpty().containsOnly(
            "These options are in more than one prepack, with a different price in each: S / Sand, M / Sand, and L / Sand. " +
                "Use the same price for each option in every prepack.",
        )
        assertThat(gbpMismatch.englishMessagesByProductName().getValue(MATTE_LEGGINGS)).isNotEmpty().containsOnly(
            "These options are in more than one prepack, with a different price in each: M / Sand. Use the same price for each option " +
                "in every prepack.",
        )
    }

    @Test
    @RunJobs
    fun `different options can be sold individually or in prepacks`() {
        val packRow = baseProductFields + mapOf(
            OPTION_1_NAME to "Size|Prepack",
            OPTION_1_VALUE to "1-2-1; S-M-L",
            OPTION_2_NAME to "Color",
            OPTION_2_VALUE to "Black",
        )
        val individualRows = listOf("S", "M", "L").map { size ->
            baseProductFields + mapOf(
                USD_PRICE_WHOLESALE to 45,
                OPTION_1_NAME to "Size",
                OPTION_1_VALUE to size,
                OPTION_2_NAME to "Color",
                OPTION_2_VALUE to "Gray",
            )
        }

        val result = submit(listOf(packRow) + individualRows)

        result.assertOverview(productsCreatedCount = 1L)
        val product = result.product(MATTE_LEGGINGS)
        assertMatteLeggings(product)
        val blackOptions = product.options.filter { it.name!!.startsWith("Black") }
        val grayOptions = product.options.filter { it.name!!.startsWith("Gray") }
        assertThat(blackOptions.map { it.name }).containsExactlyInAnyOrder("Black / S", "Black / M", "Black / L")
        assertThat(blackOptions.map { it.findPrice(USA)!!.wholesalePrice!!.amountCents }).containsOnly(36_00L)
        assertThat(blackOptions).notForIndividualSaleEqualTo(product, notForIndividualSale = true)
        assertThat(grayOptions.map { it.name }).containsExactlyInAnyOrder("Gray / S", "Gray / M", "Gray / L")
        assertThat(grayOptions.map { it.findPrice(USA)!!.wholesalePrice!!.amountCents }).containsOnly(45_00L)
        assertThat(grayOptions).notForIndividualSaleEqualTo(product, notForIndividualSale = false)
        assertThat(product.options).allSatisfy { option ->
            with(option.findPrice(USA)!!) {
                assertThat(retailPrice!!.amountCents).isEqualTo(65_00L)
                assertThat(wholesalePrice!!.currency).isEqualTo("USD")
                assertThat(retailPrice!!.currency).isEqualTo("USD")
            }
        }
        assertThat(result.prepacksByProductName.getValue(MATTE_LEGGINGS).map { it.optionNames(product) })
            .containsExactly(setOf("Black / S", "Black / M", "Black / L"))
    }

    @Test
    @RunJobs
    fun `same options cannot be sold both individually and in prepacks`() {
        val packRow = baseProductFields + mapOf(OPTION_1_NAME to "Size|Prepack", OPTION_1_VALUE to "1-2-1; S-M-L")
        val individualRows = listOf("S", "M", "L").map { size ->
            baseProductFields + mapOf(OPTION_1_NAME to "Size", OPTION_1_VALUE to size)
        }
        val glossyLeggings = PRODUCT_NAME to "Glossy Leggings"

        val result = submit(
            listOf(packRow) + individualRows + individualRows.map { it + glossyLeggings } + (packRow + glossyLeggings),
        )

        result.assertOverview(productsWithErrorsCount = 2L)
        assertThat(result.productsByName).isEmpty()
        assertThat(result.englishMessagesByProductName().values.flatten())
            .hasSize(8)
            .containsOnly(
                "These options are set to sell both on their own and in a prepack: S, M, and L. Choose one way to sell each option.",
            )
    }

    @Test
    @RunJobs
    fun `prepacks are not created without the SizePrepack option name`() {
        val result = submit(
            listOf(
                baseProductFields + mapOf(
                    OPTION_1_NAME to "Color",
                    OPTION_1_VALUE to "Blue",
                    OPTION_2_NAME to "Inseam",
                    OPTION_2_VALUE to "23\"",
                    OPTION_3_NAME to "Size",
                    OPTION_3_VALUE to "1-2-2-1; XS-S-M-L",
                ),
            ),
        )

        result.assertOverview(productsCreatedCount = 1L)
        val product = result.product(MATTE_LEGGINGS)
        assertMatteLeggings(product)
        with(product.options.single()) {
            assertThat(findPrice(USA)!!.wholesalePrice!!.amountCents).isEqualTo(36_00L)
            assertThat(findPrice(USA)!!.retailPrice!!.amountCents).isEqualTo(65_00L)
            assertThat(name).isEqualTo("Blue / 23\" / 1-2-2-1; XS-S-M-L")
            assertThat(variations.map { it.name }).containsExactly("Color", "Inseam", "Size")
            assertThat(variations.map { it.value_ }).containsExactly("Blue", "23\"", "1-2-2-1; XS-S-M-L")
        }
        assertThat(result.prepacksByProductName.getValue(MATTE_LEGGINGS)).isEmpty()
    }

    @Test
    @RunJobs
    fun `prepacks can be created when other options use Multiple`() {
        val result = submit(
            listOf(
                baseProductFields + mapOf(
                    OPTION_1_NAME to "Size|Prepack",
                    OPTION_1_VALUE to "1-2-2-1; XS-S-M-L",
                    OPTION_2_NAME to "Color|Multiple",
                    OPTION_2_VALUE to "Black, Charcoal",
                ),
            ),
        )

        result.assertOverview(productsCreatedCount = 1L)
        val product = result.product(MATTE_LEGGINGS)
        assertMatteLeggings(product)
        assertThat(product.options.map { it.name }).containsExactlyInAnyOrderElementsOf(colorSizeNames())
        with(result.prepacksByProductName.getValue(MATTE_LEGGINGS)) {
            assertThat(this).allSatisfy { prepack ->
                assertThat(prepack.type).isEqualTo(ProductCollection.Type.PREPACK)
                assertThat(prepack.name).isNull()
            }
            assertThat(map { it.optionNames(product) }).containsExactlyInAnyOrder(
                colorSizeNames(colors = listOf("Black")).toSet(),
                colorSizeNames(colors = listOf("Charcoal")).toSet(),
            )
        }
    }

    @Test
    @RunJobs
    fun `PrepackMultiple syntax creates a prepack per size ratio`() {
        val result = submit(
            listOf(
                baseProductFields + mapOf(
                    OPTION_1_NAME to "Size| PrepACK |Multiple",
                    OPTION_1_VALUE to "1-2-2-1; XS-S-M-L, 2-4-4-2; XS-S-M-L",
                    OPTION_2_NAME to "Color|Multiple",
                    OPTION_2_VALUE to "Black, Charcoal",
                ),
            ),
        )

        result.assertOverview(productsCreatedCount = 1L)
        val product = result.product(MATTE_LEGGINGS)
        assertMatteLeggings(product)
        assertThat(product.options.map { it.name }).containsExactlyInAnyOrderElementsOf(colorSizeNames())
        assertThat(result.prepacksByProductName.getValue(MATTE_LEGGINGS).map { it.optionNames(product) })
            .containsExactlyInAnyOrder(
                colorSizeNames(colors = listOf("Black")).toSet(),
                colorSizeNames(colors = listOf("Black")).toSet(),
                colorSizeNames(colors = listOf("Charcoal")).toSet(),
                colorSizeNames(colors = listOf("Charcoal")).toSet(),
            )
    }

    @Test
    @RunJobs
    fun `PrepackMultiple syntax works with Open Sizing`() {
        val result = submit(
            listOf(
                baseProductFields + mapOf(
                    OPTION_1_NAME to "Size| PrepACK |Multiple",
                    OPTION_1_VALUE to "1-2-2-1; XS-S-M-L, 2-4-4-2; XS-S-M-L",
                    MIN_ORDER_QUANTITY_TYPE to "Open Sizing",
                    CASE_QUANTITY to 1,
                ),
            ),
        )

        result.assertOverview(productsCreatedCount = 1L)
        with(result.product(MATTE_LEGGINGS)) {
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(unitMultiplier).isEqualTo(1L)
            assertThat(minOrderQuantity).isEqualTo(0L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(12L)
            assertThat(options.map { it.name }).containsExactlyInAnyOrder("XS", "S", "M", "L")
        }
        with(result.prepacksByProductName.getValue(MATTE_LEGGINGS)) {
            assertThat(this).hasSize(2)
            assertThat(this).allSatisfy { prepack ->
                assertThat(prepack.type).isEqualTo(ProductCollection.Type.PREPACK)
                assertThat(prepack.items).hasSize(4)
            }
        }
    }

    private fun sandPack(sizes: String): Map<ProductColumnIdentifier, Any> {
        return mapOf(
            OPTION_1_NAME to "Size|Prepack",
            OPTION_1_VALUE to sizes,
            OPTION_2_NAME to "Color",
            OPTION_2_VALUE to "Sand",
        )
    }

    private fun submit(rows: List<Map<ProductColumnIdentifier, Any>>): ImportRunResult {
        return bulkImportRunResults.submit(brandUser, rows, listOf(IMAGE_NAME))
    }

    private fun assertMatteLeggings(product: Product) {
        with(product) {
            assertThat(lifecycleState).isEqualTo(PUBLISHED)
            assertThat(taxonomyType!!.name).isEqualTo(FITNESS_SHORTS)
            assertThat(description).isEqualTo("Leggings")
            assertThat(unitMultiplier).isEqualTo(6L)
            assertThat(minOrderQuantity).isEqualTo(12L)
        }
    }

    private fun colorSizeNames(colors: List<String> = listOf("Black", "Charcoal")): List<String> {
        return colors.flatMap { color -> listOf("XS", "S", "M", "L").map { size -> "$color / $size" } }
    }

    private fun ProductCollection.optionNames(product: Product): Set<String?> {
        val optionNamesByToken = product.options.associate { it.token to it.name }
        return items.mapToSet { optionNamesByToken[it.productOptionToken] }
    }
}
