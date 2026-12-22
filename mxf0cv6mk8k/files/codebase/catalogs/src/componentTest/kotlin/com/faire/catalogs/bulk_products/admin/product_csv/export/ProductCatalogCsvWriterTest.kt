package com.faire.catalogs.bulk_products.admin.product_csv.export

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.CsvWriteConfig
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.PriceColumnWriterFactory
import com.faire.catalogs.bulk_products.admin.product_csv.export.service.ProductCatalogCsvWriter
import com.faire.catalogs.bulk_products.service.ProductOptionSorter
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.FakeMysqlModule
import com.faire.product.ApparelAttributeSlugs
import com.faire.product.ApparelAttributes
import com.faire.product.addEmptyVariations
import com.faire.product.buildCanadaPrice
import com.faire.product.buildEuropePrice
import com.faire.product.buildUkPrice
import com.faire.product.buildUsaPrice
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.APPAREL_FABRIC_CONTENT
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTaxonomyAttribute
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyType
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.opencsv.CSVReader
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.StringReader

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductCatalogCsvWriterTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeMysqlModule,
            TestSettingsMementoModule,
            TestStringTranslatorModule,
            ActionScopedLocaleKeyModule(),
            TestActionScopedCurrencyLocaleKeyModule(),
        )
        .build()

    private lateinit var writer: ProductCatalogCsvWriter
    private lateinit var outputStream: ByteArrayOutputStream

    @Inject
    private lateinit var priceColumnWriterFactory: PriceColumnWriterFactory

    @Inject
    private lateinit var productOptionSorter: ProductOptionSorter

    @Before
    fun setUp() {
        outputStream = ByteArrayOutputStream()
        writer = ProductCatalogCsvWriter(
            outputStream.writer(),
            priceColumnWriterFactory,
            productOptionSorter,
            CsvWriteConfig(numImageColumns = 1, withHeaderDescriptions = false),
        )
        writer.writeHeader()
    }

    @Test
    fun `writes products with all-null fields`() {
        val catalog = listOf(
            emptyStandaloneProduct(),
            emptyVariantProduct(),
        )
        writer.writeProducts(catalog)
    }

    @Test
    fun `writes products with invalid variation map`() {
        writer.writeProducts(listOf(invalidVariationMapProduct()))

        val csv = CSVReader(StringReader(outputStream.toString(Charsets.UTF_8))).readAll()
        val option1ValueIdx = csv[0].indexOf("Option 1 Value")
        assertThat(csv[2][option1ValueIdx]).isEqualTo("Red")
        assertThat(csv[3][option1ValueIdx]).isEqualTo("Blue")
        assertThat(csv[4][option1ValueIdx]).isEqualTo("Green")
    }

    @Test
    fun `exports standalone products with quotes and commas`() {
        writer.writeProducts(listOf(Product(name = "Mickey \"Mouse, Figurine", options = listOf(ProductOption()))))

        val csv = CSVReader(StringReader(outputStream.toString(Charsets.UTF_8))).readAll()
        assertThat(csv[0][1]).isEqualTo("Product Name")
        assertThat(csv[1][1]).isEqualTo("Mickey \"Mouse, Figurine")
    }

    @Test
    fun `exports weight in pounds using mass unit conversions`() {
        val catalog = listOf(
            Product(
                options = listOf(
                    ProductOption(
                        measurements = Measurements(
                            weight = 16.0,
                            massUnit = MassUnit.OUNCES,
                            length = 12.0,
                            width = 8.0,
                            height = 4.0,
                            distanceUnit = DistanceUnit.INCHES,
                        ),
                    ),
                ),
            ),
        )
        writer.writeProducts(catalog)

        val csv = CSVReader(StringReader(outputStream.toString(Charsets.UTF_8))).readAll()
        assertThat(csv[1][csv[0].indexOf("Length")]).isEqualTo("12.0")
        assertThat(csv[1][csv[0].indexOf("Width")]).isEqualTo("8.0")
        assertThat(csv[1][csv[0].indexOf("Height")]).isEqualTo("4.0")
        assertThat(csv[1][csv[0].indexOf("Weight")]).isEqualTo("1.0")
    }

    @Test
    fun `exports products with null measurements`() {
        val catalog = listOf(
            Product(options = listOf(ProductOption(measurements = null))),
        )
        writer.writeProducts(catalog)

        val csv = CSVReader(StringReader(outputStream.toString(Charsets.UTF_8))).readAll()
        assertThat(csv[1][csv[0].indexOf("Length")]).isEmpty()
        assertThat(csv[1][csv[0].indexOf("Width")]).isEmpty()
        assertThat(csv[1][csv[0].indexOf("Height")]).isEmpty()
        assertThat(csv[1][csv[0].indexOf("Weight")]).isEmpty()
    }

    @Test
    fun `exports products with CAD, EUR, GBP prices`() {
        val catalog = listOf(
            Product(
                options = listOf(
                    ProductOption(
                        prices = listOf(
                            buildUsaPrice(wholesalePriceMinor = 10_00L, retailPriceMinor = 20_00L),
                            buildCanadaPrice(wholesalePriceMinor = 12_00L, retailPriceMinor = 23_99L),
                            buildUkPrice(wholesalePriceMinor = 8_00L, retailPriceMinor = 16_00L),
                            buildEuropePrice(wholesalePriceMinor = 9_00L, retailPriceMinor = 18_00L),
                        ),
                    ),
                ),
            ),
        )
        writer.writeProducts(catalog)

        val csv = CSVReader(StringReader(outputStream.toString(Charsets.UTF_8))).readAll()
        assertThat(csv[1][csv[0].indexOf("Canada Retail Price (CAD)")]).isEqualTo("CA$23.99")
        assertThat(csv[1][csv[0].indexOf("Canada Wholesale Price (CAD)")]).isEqualTo("CA$12")
        assertThat(csv[1][csv[0].indexOf("Has CAD Prices")]).isEqualTo("True")
        assertThat(csv[1][csv[0].indexOf("United Kingdom Retail Price (GBP)")]).isEqualTo("£16")
        assertThat(csv[1][csv[0].indexOf("United Kingdom Wholesale Price (GBP)")]).isEqualTo("£8")
        assertThat(csv[1][csv[0].indexOf("Has GBP Prices")]).isEqualTo("True")
        assertThat(csv[1][csv[0].indexOf("EU Retail Price (EUR)")]).isEqualTo("€18")
        assertThat(csv[1][csv[0].indexOf("EU Wholesale Price (EUR)")]).isEqualTo("€9")
        assertThat(csv[1][csv[0].indexOf("Has EUR Prices")]).isEqualTo("True")
    }

    @Test
    fun `exports products with apparel fields`() {
        val catalog = listOf(
            Product(
                productInformation = listOf(ProductInformation(APPAREL_FABRIC_CONTENT, "100%, Fabric")),
                attributeValues = listOf(
                    ProductTaxonomyAttributeValues(
                        attribute = ProductTaxonomyAttribute(slug = ApparelAttributeSlugs.CARE_INSTRUCTIONS.id),
                        values = listOf(ProductTaxonomyAttributeValue(value_ = ApparelAttributes.HAND_WASH)),
                    ),
                    ProductTaxonomyAttributeValues(
                        attribute = ProductTaxonomyAttribute(slug = ApparelAttributeSlugs.SEASON.id),
                        values = listOf(ProductTaxonomyAttributeValue(value_ = ApparelAttributes.SPRING_SUMMER)),
                    ),
                ),
                options = listOf(ProductOption()),
            ),
            Product(
                productInformation = listOf(ProductInformation(APPAREL_FABRIC_CONTENT, "100% Sweater")),
                options = listOf(ProductOption()),
            ),
        )
        writer.writeProducts(catalog)

        val csv = CSVReader(StringReader(outputStream.toString(Charsets.UTF_8))).readAll()
        assertThat(csv[1][csv[0].indexOf("Fabric Content")]).isEqualTo("100%, Fabric")
        assertThat(csv[1][csv[0].indexOf("Care Instructions")]).isEqualTo(ApparelAttributes.HAND_WASH)
        assertThat(csv[1][csv[0].indexOf("Season")]).isEqualTo(ApparelAttributes.SPRING_SUMMER)
        assertThat(csv[2][csv[0].indexOf("Fabric Content")]).isEqualTo("100% Sweater")
        assertThat(csv[2][csv[0].indexOf("Care Instructions")]).isEmpty()
        assertThat(csv[2][csv[0].indexOf("Season")]).isEmpty()
    }

    @Test
    fun `renders whatever available units it is handed`() {
        writer.writeProducts(listOf(tShirt()))

        val csv = CSVReader(StringReader(outputStream.toString(Charsets.UTF_8))).readAll()
        assertThat(csv[1][csv[0].indexOf("Available Units")]).isEqualTo("-10")
    }

    @Test
    fun `writes one header cell per configured image column`() {
        val csv = writeCatalog(numImageColumns = 2, catalog = listOf())

        assertThat(csv[0]).isEqualTo(expectedHeaders(numImageColumns = 2))
    }

    @Test
    fun `exports every column of a standalone product`() {
        val csv = writeCatalog(numImageColumns = 2, catalog = listOf(mickeyMouseFigurine()))

        assertThat(csv).hasSize(2)
        assertThat(csv[1]).isEqualTo(
            arrayOf(
                MICKEY_MOUSE_TOKEN,
                "Mickey Mouse Figurine",
                "MM",
                "False",
                "$10",
                "$19.99",
                "False",
                "",
                "",
                "False",
                "",
                "",
                "False",
                "",
                "",
                "12",
                "24",
                "",
                "11-11-11",
                MICKEY_MOUSE_DESCRIPTION,
                "",
                "",
                "",
                "False",
                "",
                "",
                "http://i/mm-h.jpg",
                "http://i/mm-p1.jpg",
                "Arm Band",
                "1.1",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "True",
                "$1",
                "",
                "False",
            ),
        )
    }

    @Test
    fun `exports every column of a variant product`() {
        val csv = writeCatalog(numImageColumns = 2, catalog = listOf(nedFlandersFigurine()))

        assertThat(csv[1]).isEqualTo(
            arrayOf(
                NED_FLANDERS_TOKEN,
                "Ned Flanders Figurine",
                "",
                "True",
                "$15",
                "$29.99",
                "False",
                "",
                "",
                "False",
                "",
                "",
                "False",
                "",
                "",
                "12",
                "36",
                "",
                "",
                "Funny Ned Flanders figurine!",
                "",
                "",
                "",
                "False",
                "",
                "",
                "http://i/nf-h.jpg",
                "",
                "Beaded/Stretch/Woven Bracelet",
                "",
                "",
                "",
                "",
                "Pose",
                "",
                "Style",
                "",
                "",
                "",
                "",
                "",
                "$1.50",
                "",
                "False",
            ),
        )
    }

    @Test
    fun `exports every column of the option rows of a variant product, ordered by the variation map`() {
        val csv = writeCatalog(numImageColumns = 2, catalog = listOf(nedFlandersFigurine()))

        assertThat(csv).hasSize(6)
        assertThat(csv[2]).isEqualTo(
            arrayOf(
                NED_WAVING_PJS_TOKEN,
                "",
                "NF-WA-PJ",
                "True",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "22-11-11",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "http://i/nf-wp.jpg",
                "",
                "",
                "",
                "2.2",
                "2.3",
                "2.4",
                "",
                "Waving",
                "",
                "PJs",
                "",
                "",
                "12/10/19",
                "True",
                "",
                "",
                "",
            ),
        )
        assertThat(csv[3]).isEqualTo(
            arrayOf(
                NED_WAVING_NORMAL_TOKEN,
                "",
                "NF-WA-NO",
                "True",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "22-33-33",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "http://i/nf-wn.jpg",
                "",
                "",
                "4.1",
                "4.2",
                "",
                "4.4",
                "",
                "Waving",
                "",
                "Normal",
                "",
                "",
                "12/12/19",
                "False",
                "",
                "",
                "",
            ),
        )
        assertThat(csv[4]).isEqualTo(
            arrayOf(
                NED_SURPRISED_PJS_TOKEN,
                "",
                "NF-SU-PJ",
                "True",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "22-22-22",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "http://i/nf-sp.jpg",
                "",
                "",
                "3.1",
                "",
                "3.3",
                "3.4",
                "",
                "Surprised",
                "",
                "PJs",
                "",
                "",
                "12/11/19",
                "False",
                "",
                "",
                "",
            ),
        )
        assertThat(csv[5]).isEqualTo(
            arrayOf(
                NED_SURPRISED_NORMAL_TOKEN,
                "",
                "NF-SU-NO",
                "True",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "22-44-44",
                "",
                "",
                "",
                "",
                "",
                "",
                "",
                "http://i/nf-sn.jpg",
                "",
                "",
                "5.1",
                "5.2",
                "5.3",
                "",
                "",
                "Surprised",
                "",
                "Normal",
                "",
                "",
                "",
                "True",
                "",
                "",
                "",
            ),
        )
    }

    @Test
    fun `exports each product followed by its own option rows`() {
        val csv = writeCatalog(
            numImageColumns = 2,
            catalog = listOf(mickeyMouseFigurine(), nedFlandersFigurine()),
        )

        val tokenIdx = csv[0].indexOf("Token")
        assertThat(csv.drop(1).map { it[tokenIdx] }).containsExactly(
            MICKEY_MOUSE_TOKEN,
            NED_FLANDERS_TOKEN,
            NED_WAVING_PJS_TOKEN,
            NED_WAVING_NORMAL_TOKEN,
            NED_SURPRISED_PJS_TOKEN,
            NED_SURPRISED_NORMAL_TOKEN,
        )
    }

    private fun writeCatalog(numImageColumns: Int, catalog: List<Product>): List<Array<String>> {
        val catalogOutputStream = ByteArrayOutputStream()
        val catalogWriter = ProductCatalogCsvWriter(
            catalogOutputStream.writer(),
            priceColumnWriterFactory,
            productOptionSorter,
            CsvWriteConfig(numImageColumns = numImageColumns, withHeaderDescriptions = false),
        )
        catalogWriter.writeHeader()
        catalogWriter.writeProducts(catalog)

        return CSVReader(StringReader(catalogOutputStream.toString(Charsets.UTF_8))).readAll()
    }
}

private const val MICKEY_MOUSE_TOKEN = "p_mickeymousefigurine"
private const val NED_FLANDERS_TOKEN = "p_nedflandersfigurine"
private const val NED_WAVING_PJS_TOKEN = "po_nedflanderswavingpjs"
private const val NED_SURPRISED_PJS_TOKEN = "po_nedflanderssurprisedpjs"
private const val NED_WAVING_NORMAL_TOKEN = "po_nedflanderswavingnormal"
private const val NED_SURPRISED_NORMAL_TOKEN = "po_nedflanderssurprisednormal"

private const val MICKEY_MOUSE_DESCRIPTION =
    "Disney's Mickey Mouse porcelain figurine decorated with the character's distinctive colors, " +
        "contrasting red, black and white gloves."

private val CSV_HEADERS = listOf(
    "Token",
    "Product Name",
    "SKU",
    "Active",
    "Wholesale Price",
    "Retail Price",
    "Has CAD Prices",
    "Canada Wholesale Price (CAD)",
    "Canada Retail Price (CAD)",
    "Has GBP Prices",
    "United Kingdom Wholesale Price (GBP)",
    "United Kingdom Retail Price (GBP)",
    "Has EUR Prices",
    "EU Wholesale Price (EUR)",
    "EU Retail Price (EUR)",
    "Case Size",
    "Minimum Order Quantity",
    "Available Units",
    "Tariff Code",
    "Description",
    "Fabric Content",
    "Care Instructions",
    "Season",
    "Available for Pre-Order",
    "Ship By Date",
    "Order By Date",
    "Image",
    "Product Type",
    "Length",
    "Width",
    "Height",
    "Weight",
    "Option 1 Name",
    "Option 1 Value",
    "Option 2 Name",
    "Option 2 Value",
    "Option 3 Name",
    "Option 3 Value",
    "Backordered Until",
    "Has Testers",
    "Tester Price",
    "Made in Country",
    "Allow Sales When Out of Stock",
)

private fun expectedHeaders(numImageColumns: Int): Array<String> {
    val headers = CSV_HEADERS.toMutableList()
    val imageIdx = headers.indexOf("Image")
    repeat(numImageColumns - 1) { headers.add(imageIdx, "Image") }

    return headers.toTypedArray()
}

private fun mickeyMouseFigurine(): Product {
    return Product(
        token = MICKEY_MOUSE_TOKEN,
        name = "Mickey Mouse Figurine",
        description = MICKEY_MOUSE_DESCRIPTION,
        lifecycleState = UNPUBLISHED,
        unitMultiplier = 12L,
        minOrderQuantity = 24L,
        preorderable = false,
        allowSalesWhenOutOfStock = false,
        taxonomyType = TaxonomyType(name = "Arm Band"),
        testerPrices = listOf(
            ProductTesterPrice(
                geoConstraint = USA_GEOCONSTRAINT,
                testerPrice = moneyOf(1_00L, CurrencyUnit.USD),
            ),
        ),
        images = listOf(
            Image(type = Image.Type.HERO, url = "http://i/mm-h.jpg"),
            Image(type = Image.Type.PRODUCT, sequence = 1, url = "http://i/mm-p1.jpg"),
        ),
        options = listOf(
            ProductOption(
                brandCode = "MM",
                tariffCode = "11-11-11",
                measurements = Measurements(length = 1.1),
                prices = listOf(buildUsaPrice(wholesalePriceMinor = 10_00L, retailPriceMinor = 19_99L)),
                hasTesters = true,
            ),
        ),
    )
}

private fun nedFlandersFigurine(): Product {
    return Product(
        token = NED_FLANDERS_TOKEN,
        name = "Ned Flanders Figurine",
        description = "Funny Ned Flanders figurine!",
        lifecycleState = PUBLISHED,
        unitMultiplier = 12L,
        minOrderQuantity = 36L,
        preorderable = false,
        allowSalesWhenOutOfStock = false,
        taxonomyType = TaxonomyType(name = "Beaded/Stretch/Woven Bracelet"),
        testerPrices = listOf(
            ProductTesterPrice(
                geoConstraint = USA_GEOCONSTRAINT,
                testerPrice = moneyOf(1_50L, CurrencyUnit.USD),
            ),
        ),
        images = listOf(Image(type = Image.Type.HERO, url = "http://i/nf-h.jpg")),
        variationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(name = "Pose", values = listOf("Waving", "Surprised")),
                ProductVariationMap.Entry(name = "Style", values = listOf("PJs", "Normal")),
            ),
        ),
        options = listOf(
            ProductOption(
                token = NED_WAVING_PJS_TOKEN,
                brandCode = "NF-WA-PJ",
                tariffCode = "22-11-11",
                lifecycleState = PUBLISHED,
                state = Product.State.SALES_PAUSED,
                backorderedUntilDate = dateMillis(2019, 12, 10),
                variations = listOf(variation("Pose", "Waving"), variation("Style", "PJs")),
                prices = listOf(buildUsaPrice(wholesalePriceMinor = 15_00L, retailPriceMinor = 29_99L)),
                images = listOf(Image(url = "http://i/nf-wp.jpg")),
                hasTesters = true,
                measurements = Measurements(length = null, width = 2.2, height = 2.3, weight = 2.4),
            ),
            ProductOption(
                token = NED_SURPRISED_PJS_TOKEN,
                brandCode = "NF-SU-PJ",
                tariffCode = "22-22-22",
                lifecycleState = PUBLISHED,
                state = Product.State.SALES_PAUSED,
                backorderedUntilDate = dateMillis(2019, 12, 11),
                variations = listOf(variation("Pose", "Surprised"), variation("Style", "PJs")),
                prices = listOf(buildUsaPrice(wholesalePriceMinor = 15_00L, retailPriceMinor = 29_99L)),
                images = listOf(Image(url = "http://i/nf-sp.jpg")),
                hasTesters = false,
                measurements = Measurements(length = 3.1, width = null, height = 3.3, weight = 3.4),
            ),
            ProductOption(
                token = NED_WAVING_NORMAL_TOKEN,
                brandCode = "NF-WA-NO",
                tariffCode = "22-33-33",
                lifecycleState = PUBLISHED,
                state = Product.State.SALES_PAUSED,
                backorderedUntilDate = dateMillis(2019, 12, 12),
                variations = listOf(variation("Pose", "Waving"), variation("Style", "Normal")),
                prices = listOf(buildUsaPrice(wholesalePriceMinor = 15_00L, retailPriceMinor = 29_99L)),
                images = listOf(Image(url = "http://i/nf-wn.jpg")),
                hasTesters = false,
                measurements = Measurements(length = 4.1, width = 4.2, height = null, weight = 4.4),
            ),
            ProductOption(
                token = NED_SURPRISED_NORMAL_TOKEN,
                brandCode = "NF-SU-NO",
                tariffCode = "22-44-44",
                lifecycleState = PUBLISHED,
                variations = listOf(variation("Pose", "Surprised"), variation("Style", "Normal")),
                prices = listOf(buildUsaPrice(wholesalePriceMinor = 15_00L, retailPriceMinor = 29_99L)),
                images = listOf(Image(url = "http://i/nf-sn.jpg")),
                hasTesters = true,
                measurements = Measurements(length = 5.1, width = 5.2, height = 5.3, weight = null),
            ),
        ),
    )
}

private fun tShirt(): Product {
    return Product(
        name = "T Shirt",
        lifecycleState = UNPUBLISHED,
        unitMultiplier = 12L,
        options = listOf(
            ProductOption(
                lifecycleState = UNPUBLISHED,
                availableUnits = -10L,
                prices = listOf(buildUsaPrice(wholesalePriceMinor = 10_00L, retailPriceMinor = 19_99L)),
                images = listOf(Image(url = "http://i/nf-wp.jpg")),
            ),
        ),
    )
}

private fun variation(name: String, value: String): ProductVariation {
    return ProductVariation(name = name, value_ = value)
}

private fun dateMillis(year: Int, month: Int, date: Int): Long {
    return DateTime(year, month, date, 0, 0, DateTimeZone.UTC).millis
}

private fun emptyStandaloneProduct(): Product {
    return Product(options = listOf(emptyDefaultOption()))
}

private fun emptyDefaultOption(): ProductOption {
    return ProductOption()
}

private fun emptyVariantProduct(): Product {
    return Product().addEmptyVariations()
}

private fun invalidVariationMapProduct(): Product {
    val variationMap = ProductVariationMap(
        entries = listOf(
            ProductVariationMap.Entry(
                name = "invalid-name",
                values = listOf("invalid-value"),
            ),
        ),
    )

    return Product()
        .addEmptyVariations()
        .copy(variationMap = variationMap)
}
