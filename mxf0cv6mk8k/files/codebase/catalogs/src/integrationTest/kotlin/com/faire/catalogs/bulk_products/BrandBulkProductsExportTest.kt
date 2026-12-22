package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.AUD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CAD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.EUR_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.GBP_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ITEM_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.KEEP_ACTIVE_PAST_ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ON_HAND_INVENTORY_ORIGINAL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_STATUS
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.ORDER_BY_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_DIMENSIONS_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_HEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_LENGTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WEIGHT_UNIT
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PACKAGED_WIDTH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PREORDERABLE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME_ENGLISH
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SELLING_METHOD
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_END_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.SHIP_BY_START_DATE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.service.isStandardForBulkProductUpload
import com.faire.catalogs.products.updateShopPreferences
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.asHumanReadableShorthand
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.products.createProductRelativePosition
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ShopPreferences
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3.AUS
import com.faire.proto.iso3166.ISO3166Alpha3.CAN
import com.faire.proto.iso3166.ISO3166Alpha3.GBR
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.DistanceUnit.CENTIMETERS
import com.faire.proto.measurements.MassUnit.KILOGRAMS
import com.faire.proto.measurements.Measurements
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.AUD
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val EXPORTED_DATE_PATTERN = "yyyy-MM-dd"
private const val BLANKET = "Blanket"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
internal class BrandBulkProductsExportTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(BLANKET)
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `on hand inventory is exported for tracked and untracked options`() {
        val fullyCommitted = productBuilderProvider.get().setName("Fully committed").build(brandUser.brand)
        val partiallyCommitted = productBuilderProvider.get().setName("Partially committed").build(brandUser.brand)
        val colors = productBuilderProvider.get()
            .setName("Colors")
            .setProductOptions(
                listOf("red", "blue", "green").map { color ->
                    ProductOption(variations = listOf(ProductVariation("color", color)))
                },
            )
            .build(brandUser.brand)
        val colorOptions = colors.options.associateBy { it.variations.single().value_ }
        setOnHandUnits(fullyCommitted.options.single(), InventoryQuantity.Quantity(8L))
        setOnHandUnits(partiallyCommitted.options.single(), InventoryQuantity.Quantity(12L))
        setOnHandUnits(colorOptions.getValue("red"), InventoryQuantity.Quantity(20L))
        setOnHandUnits(colorOptions.getValue("blue"), InventoryQuantity.Quantity(30L))
        setOnHandUnits(colorOptions.getValue("green"), InventoryQuantity.Untracked)
        orderInventoryTestUtils.resetCommittedUnits(fullyCommitted.options.single().token!!.toToken(), 8L)
        orderInventoryTestUtils.resetCommittedUnits(partiallyCommitted.options.single().token!!.toToken(), 4L)

        val rows = exportRows(fullyCommitted, partiallyCommitted, colors)

        val onHandByProductAndOption = rows.associate { row ->
            (row[PRODUCT_TOKEN] to row[OPTION_1_VALUE].orEmpty()) to
                (row[ON_HAND_INVENTORY].orEmpty() to row[ON_HAND_INVENTORY_ORIGINAL].orEmpty())
        }
        assertThat(onHandByProductAndOption).isEqualTo(
            mapOf(
                (fullyCommitted.token to "") to ("8" to "8"),
                (partiallyCommitted.token to "") to ("12" to "12"),
                (colors.token to "red") to ("20" to "20"),
                (colors.token to "blue") to ("30" to "30"),
                (colors.token to "green") to ("" to ""),
            ),
        )
    }

    @Test
    @RunJobs
    fun `products without a custom sort position are exported`() {
        brandUser.updateShopPreferences(ShopPreferences(useCustomProductSort = true))
        val positioned = productBuilderProvider.get().setName("Positioned").build(brandUser.brand)
        val unpositioned = productBuilderProvider.get().setName("Unpositioned").build(brandUser.brand)
        serviceEventFixture.createProductRelativePosition(
            productToken = positioned.token!!.toToken(),
            brandToken = brandUser.getBrandToken(),
            makerRelativePosition = 0L,
        )

        val rows = exportRows(positioned, unpositioned)

        assertThat(rows.map { it[PRODUCT_TOKEN] to it[PRODUCT_NAME_ENGLISH] }).containsExactlyInAnyOrder(
            positioned.token to "Positioned",
            unpositioned.token to "Unpositioned",
        )
    }

    @Test
    @RunJobs
    fun `mixed preorder and immediate options export their own ship windows`() {
        val now = clock.currentDateTime()
        val smallShipDate = now.plusMonths(2)
        val mediumShipDate = now.plusMonths(10)
        val orderByDate = now.plusDays(1)
        val mixedOrderability = productBuilderProvider.get()
            .setName("Mixed Product")
            .setTaxonomyType(BLANKET)
            .setLifecycleState(DRAFT)
            .setMinOrderQuantity(6L)
            .setOrderByDate(orderByDate.millis)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), PREORDER, smallShipDate, 30)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), PREORDER, mediumShipDate, 20)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "L")), IMMEDIATE)
            .build(brandUser.brand)
        val mixedShipWindows = productBuilderProvider.get()
            .setName("Mixed Shipping Window Product")
            .setTaxonomyType(BLANKET)
            .setLifecycleState(DRAFT)
            .setMinOrderQuantity(6L)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "S")), PREORDER, smallShipDate, 30)
            .addOrderabilityProductOption(listOf(ProductVariation("Size", "M")), PREORDER, mediumShipDate, 20)
            .build(brandUser.brand)

        val rows = exportRows(mixedOrderability, mixedShipWindows)

        val orderabilityColumns = listOf(
            OPTION_STATUS,
            PREORDERABLE,
            SHIP_BY_START_DATE,
            SHIP_BY_END_DATE,
            ORDER_BY_DATE,
            KEEP_ACTIVE_PAST_ORDER_BY_DATE,
        )
        assertThat(
            rows.associate { row ->
                (row.getValue(PRODUCT_NAME_ENGLISH) to row.getValue(OPTION_1_VALUE)) to
                    orderabilityColumns.map { row[it].orEmpty() }
            },
        ).isEqualTo(
            mapOf(
                ("Mixed Product" to "S") to preorderCells(smallShipDate, 30, orderByDate = orderByDate),
                ("Mixed Product" to "M") to preorderCells(mediumShipDate, 20, orderByDate = orderByDate),
                ("Mixed Product" to "L") to listOf("Published", "No", "", "", "", ""),
                ("Mixed Shipping Window Product" to "S") to preorderCells(smallShipDate, 30, orderByDate = smallShipDate),
                ("Mixed Shipping Window Product" to "M") to preorderCells(mediumShipDate, 20, orderByDate = mediumShipDate),
            ),
        )
        with(rows.first { it[PRODUCT_NAME_ENGLISH] == "Mixed Product" }) {
            assertThat(getValue(STATUS_V2)).isEqualTo("Draft")
            assertThat(getValue(CASE_QUANTITY)).isEqualTo("6")
            assertThat(getValue(MINIMUM_ORDER_QUANTITY)).isEqualTo("6")
            assertThat(getValue(SELLING_METHOD)).isEqualTo("By the case")
            assertThat(getValue(OPTION_1_NAME)).isEqualTo("Size")
        }
    }

    @Test
    @RunJobs
    fun `explicitly selected unpublished products are exported but deleted products are not`() {
        val published = productBuilderProvider.get().setName("Published").build(brandUser.brand)
        val draft = productBuilderProvider.get().setName("Draft").setLifecycleState(DRAFT).build(brandUser.brand)
        val unpublished = productBuilderProvider.get().setName("Unpublished").setLifecycleState(UNPUBLISHED)
            .build(brandUser.brand)
        val deleted = productBuilderProvider.get().setName("Deleted").setLifecycleState(SOFT_DELETED)
            .build(brandUser.brand)

        val rows = exportRows(published, draft, unpublished, deleted)

        assertThat(rows.map { it[PRODUCT_TOKEN] })
            .containsExactlyInAnyOrder(published.token, draft.token, unpublished.token)
    }

    @Test
    @RunJobs
    fun `draft products with partial prices export and re-import unchanged`() {
        val prices = listOf(
            price(GeoConstraint(country = USA), 24_00L, USD),
            price(GeoConstraint(country = CAN), 26_00L, CAD),
            price(GeoConstraint(country = GBR), 18_00L, GBP),
            price(GeoConstraint(countryGroup = EUROPEAN_UNION), 19_00L, EUR),
            price(GeoConstraint(country = AUS), 25_00L, AUD),
        )
        val allPricesOption = ProductOption(wholesalePriceCents = 24_00L, retailPriceCents = 48_00L, prices = prices)
        val allPrices = draftBlanket("Super Duper Blanket 1", allPricesOption)
        val missingRetail = draftBlanket(
            "Super Duper Blanket 2",
            allPricesOption.copy(
                retailPriceCents = 0L,
                prices = prices.map { it.copy(retailPrice = it.retailPrice!!.copy(amountCents = 0L)) },
            ),
        )
        val missingWholesale = draftBlanket(
            "Super Duper Blanket 3",
            allPricesOption.copy(
                wholesalePriceCents = 0L,
                prices = prices.map { it.copy(wholesalePrice = it.wholesalePrice!!.copy(amountCents = 0L)) },
            ),
        )

        val sheet = testBulkProductSheetCreator.exportProductSheetBytes(
            brandUser,
            listOf(allPrices.token!!, missingRetail.token!!, missingWholesale.token!!),
        )

        val wholesale = mapOf(
            USD_PRICE_WHOLESALE to "$24.00",
            CAD_PRICE_WHOLESALE to "$26.00",
            GBP_PRICE_WHOLESALE to "£18.00",
            EUR_PRICE_WHOLESALE to "€19.00",
            AUD_PRICE_WHOLESALE to "$25.00",
        )
        val retail = mapOf(
            USD_PRICE_RETAIL to "$48.00",
            CAD_PRICE_RETAIL to "$52.00",
            GBP_PRICE_RETAIL to "£36.00",
            EUR_PRICE_RETAIL to "€38.00",
            AUD_PRICE_RETAIL to "$50.00",
        )
        val priceColumns = (wholesale + retail).keys
        val rowsByToken = testBulkProductSheetCreator.productRows(brandUser, sheet).associateBy { it[PRODUCT_TOKEN] }
        assertThat(rowsByToken.mapValues { (_, row) -> priceColumns.associateWith { row[it] } }).isEqualTo(
            mapOf(
                allPrices.token to wholesale + retail,
                missingRetail.token to wholesale + retail.mapValues { (_, price) -> zeroed(price) },
                missingWholesale.token to retail + wholesale.mapValues { (_, price) -> zeroed(price) },
            ),
        )
        bulkImportRunResults.submitSpreadsheet(brandUser, sheet).assertOverview(productsUnchangedCount = 3L)
    }

    @Test
    @RunJobs
    fun `selling method is exported from the unit multiplier and open sizing`() {
        val openSizing = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .setPerStyleMinOrderQuantity(5L)
            .setUnitMultiplier(1L)
            .build(brandUser.brand)
        val byTheItem = productBuilderProvider.get().setUnitMultiplier(1L).build(brandUser.brand)
        val byTheCase = productBuilderProvider.get().setUnitMultiplier(10L).build(brandUser.brand)

        val rows = exportRows(openSizing, byTheItem, byTheCase)

        assertThat(rows.associate { it[PRODUCT_TOKEN] to it[SELLING_METHOD] }).isEqualTo(
            mapOf(
                openSizing.token to "Open sizing",
                byTheItem.token to "By the item",
                byTheCase.token to "By the case",
            ),
        )
    }

    @Test
    @RunJobs
    fun `measurements are exported in their original units`() {
        val measurements = Measurements(weight = 1.0, massUnit = KILOGRAMS, length = 1.0, distanceUnit = CENTIMETERS)
        val product = productWithMeasurements(measurements)

        val row = exportRows(product).single()

        val expected = exportedMeasurementCells(unit = "cm", length = "1.00")
        assertThat(expected.keys.associateWith { row[it].orEmpty() }).isEqualTo(expected)
    }

    @Test
    @RunJobs
    fun `non-standard distance units are exported as is`() {
        val nonStandardUnits = DistanceUnit.entries
            .filterNot { it.isStandardForBulkProductUpload() || it == DistanceUnit.DISTANCE_UNIT_UNKNOWN }
        val productsByUnit = nonStandardUnits.associateWith { unit ->
            productWithMeasurements(
                Measurements(weight = 1.0, massUnit = KILOGRAMS, height = 1.0, distanceUnit = unit),
            )
        }

        val rowsByToken = exportRows(*productsByUnit.values.toTypedArray()).associateBy { it[PRODUCT_TOKEN] }

        for ((unit, product) in productsByUnit) {
            val row = rowsByToken.getValue(product.token)
            val expected = exportedMeasurementCells(unit = unit.asHumanReadableShorthand()!!, height = "1.00")
            assertThat(expected.keys.associateWith { row[it].orEmpty() }).isEqualTo(expected)
        }
    }

    private fun exportedMeasurementCells(
        unit: String,
        length: String = "",
        height: String = "",
    ): Map<ProductColumnIdentifier, String> {
        return mapOf(
            ITEM_WEIGHT to "1.00",
            ITEM_WEIGHT_UNIT to "kg",
            ITEM_LENGTH to length,
            ITEM_WIDTH to "",
            ITEM_HEIGHT to height,
            ITEM_DIMENSIONS_UNIT to unit,
            PACKAGED_WEIGHT to "1.00",
            PACKAGED_WEIGHT_UNIT to "kg",
            PACKAGED_LENGTH to length,
            PACKAGED_WIDTH to "",
            PACKAGED_HEIGHT to height,
            PACKAGED_DIMENSIONS_UNIT to unit,
        )
    }

    private fun productWithMeasurements(measurements: Measurements): Product {
        return productBuilderProvider.get()
            .setProductOptions(listOf(ProductOption(measurements = measurements, caseMeasurements = measurements)))
            .build(brandUser.brand)
    }

    private fun draftBlanket(name: String, option: ProductOption): Product {
        return productBuilderProvider.get()
            .setName(name)
            .setTaxonomyType(BLANKET)
            .setLifecycleState(DRAFT)
            .setProductOptions(listOf(option))
            .build(brandUser.brand)
    }

    private fun price(geoConstraint: GeoConstraint, wholesaleCents: Long, currency: CurrencyUnit): ProductOption.Price {
        return ProductOption.Price(
            geoConstraint = geoConstraint,
            wholesalePrice = moneyOf(wholesaleCents, currency),
            retailPrice = moneyOf(wholesaleCents * 2, currency),
        )
    }

    private fun preorderCells(shipDate: DateTime, shipWindowDays: Int, orderByDate: DateTime): List<String> {
        return listOf(
            "Published",
            "Yes",
            date(shipDate),
            date(shipDate.plusDays(shipWindowDays)),
            date(orderByDate),
            "No",
        )
    }

    private fun zeroed(price: String): String = "${price.take(1)}0.00"

    private fun date(dateTime: DateTime): String = dateTime.toString(EXPORTED_DATE_PATTERN)

    private fun setOnHandUnits(option: ProductOption, onHandUnits: InventoryQuantity) {
        orderInventoryTestUtils.resetOnHandUnits(option.token!!.toToken(), onHandUnits)
    }

    private fun exportRows(vararg products: Product): List<Map<ProductColumnIdentifier, String>> {
        return testBulkProductSheetCreator.exportProductRows(brandUser, products.map { it.token!! })
    }
}
