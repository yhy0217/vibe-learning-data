package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkPrepackExporter
import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.ProductToProductOrOptionDataConverter
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries.PrepackItemOfProduct
import com.faire.common.DateTimes
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductVariationOptionNames
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.CountryGroup.EUROPEAN_UNION
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection.State
import com.faire.proto.data.ProductCollection.State.DRAFT
import com.faire.proto.data.ProductCollection.State.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.iso3166.ISO3166Alpha3.CAN
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkPrepackExporterTest {
    @Test
    fun `get proper invalid reason for unknown option token in PUBLISHED collection`() {
        val invalidReason = BulkPrepackExporter.getInvalidPrepackReason(
            optionLookup = mapOf(),
            optionInPrepackToken = "po_foobar".toToken(),
            productCollectionToken = "pc_prepack".toToken(),
            productCollectionState = PUBLISHED,
        )

        assertThat(invalidReason).isEqualTo("Could not export PUBLISHED pc_prepack with unknown option token po_foobar")
    }

    @Test
    fun `unknown option token in DRAFT collection is valid`() {
        val invalidReason = BulkPrepackExporter.getInvalidPrepackReason(
            optionLookup = mapOf(),
            optionInPrepackToken = "po_foobar".toToken(),
            productCollectionToken = "pc_prepack".toToken(),
            productCollectionState = DRAFT,
        )

        assertThat(invalidReason).isNull()
    }

    @Test
    fun `get proper invalid reason for option without size variation`() {
        val optionWithoutSize = ProductOption(token = "po_noSize")

        for (state in BulkPrepackExporter.EXPORTABLE_PREPACK_COLLECTION_STATES) {
            val invalidReason = BulkPrepackExporter.getInvalidPrepackReason(
                optionLookup = mapOf(optionWithoutSize.token!! to optionWithoutSize),
                optionInPrepackToken = optionWithoutSize.token!!.toToken(),
                productCollectionToken = "pc_prepack".toToken(),
                productCollectionState = state,
            )
            assertThat(invalidReason).isEqualTo("Could not export pc_prepack due to po_noSize missing Size variation")
        }
    }

    @Test
    fun `no invalid reason if option has size variation`() {
        val optionWithSize = ProductOption(
            token = "po_hasSize",
            variations = listOf(ProductVariation("Size", "S")),
        )

        for (state in BulkPrepackExporter.EXPORTABLE_PREPACK_COLLECTION_STATES) {
            val invalidReason = BulkPrepackExporter.getInvalidPrepackReason(
                optionLookup = mapOf(optionWithSize.token!! to optionWithSize),
                optionInPrepackToken = optionWithSize.token!!.toToken(),
                productCollectionToken = "pc_prepack".toToken(),
                productCollectionState = state,
            )
            assertThat(invalidReason).isNull()
        }
    }

    @Test
    fun `renders prepack option1Value with quantity dash size notation`() {
        val product = productWithSizes(listOf("S" to 1L, "M" to 2L, "L" to 2L, "XL" to 1L))
        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        assertThat(output).hasSize(1)
        with(output.single()) {
            assertThat(option1Name).isEqualTo("Size|Prepack")
            assertThat(option1Value).isEqualTo("1–2–2–1;S–M–L–XL")
            assertThat(optionStatus).isEqualTo(ProductOrOptionStatus.PUBLISHED)
        }
    }

    @Test
    fun `exports a published prepack that cannot fill a pack as out of stock`() {
        val product = productWithSizes(listOf("S" to 1L, "M" to 2L))
        val inventory = product.options.associate { option ->
            val size = option.variations.single { it.name == "Size" }.value_
            option.token!!.toToken<PRODUCT_OPTION>() to InventoryQuantity.Quantity(if (size == "M") 1L else 10L)
        }

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), inventory)

        assertThat(output.single().optionStatus).isEqualTo(ProductOrOptionStatus.OUT_OF_STOCK)
    }

    @Test
    fun `collapses USD price to null when options in the prepack disagree`() {
        val product = productWithSizes(
            listOf(
                size("S", quantity = 1L, usdWholesale = 10_00L, usdRetail = 20_00L),
                size("M", quantity = 1L, usdWholesale = 20_00L, usdRetail = 40_00L),
            ),
        )

        // Seed the converter with non-null product-level prices so the assertions prove getPrepackRows actively
        // collapses disagreeing options to null rather than merely inheriting an empty product-level value.
        val productLevelData = ProductOrOptionData(
            wholesalePrice = moneyOf(99_00L, CurrencyUnit.USD),
            retailPrice = moneyOf(199_00L, CurrencyUnit.USD),
        )
        val output = exporter(productLevelData)
            .getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        with(output.single()) {
            assertThat(wholesalePrice).isNull()
            assertThat(retailPrice).isNull()
        }
    }

    @Test
    fun `keeps shared USD price when options in the prepack agree`() {
        val sharedWholesale = moneyOf(10_00L, CurrencyUnit.USD)
        val sharedRetail = moneyOf(20_00L, CurrencyUnit.USD)
        val product = productWithSizes(
            listOf(
                size("S", quantity = 1L, usdWholesale = 10_00L, usdRetail = 20_00L),
                size("M", quantity = 1L, usdWholesale = 10_00L, usdRetail = 20_00L),
            ),
        )

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        with(output.single()) {
            assertThat(wholesalePrice).isEqualTo(sharedWholesale)
            assertThat(retailPrice).isEqualTo(sharedRetail)
        }
    }

    @Test
    fun `collapses SKU and image to null when options in the prepack disagree`() {
        val image1 = Image(url = "https://cdn.faire.com/image1.jpg")
        val image2 = Image(url = "https://cdn.faire.com/image2.jpg")
        val product = productWithSizes(
            listOf(
                size("S", quantity = 1L, sku = "A", image = image1),
                size("M", quantity = 1L, sku = "B", image = image2),
            ),
        )

        // Seed the converter with non-null product-level sku/image so the assertions prove getPrepackRows actively
        // collapses disagreeing options to null rather than merely inheriting an empty product-level value.
        val productLevelData = ProductOrOptionData(
            sku = "PRODUCT_LEVEL_SKU",
            optionImage = "https://cdn.faire.com/product.jpg",
        )
        val output = exporter(productLevelData)
            .getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        with(output.single()) {
            assertThat(sku).isNull()
            assertThat(optionImage).isNull()
        }
    }

    @Test
    fun `collapses individual measurement components independently`() {
        val matchingLengthWidth = Measurements(
            weight = 1.0,
            length = 2.0,
            width = 3.0,
            height = 4.0,
            massUnit = MassUnit.KILOGRAMS,
            distanceUnit = DistanceUnit.CENTIMETERS,
        )
        val product = productWithSizes(
            listOf(
                size("S", quantity = 1L, measurements = matchingLengthWidth),
                size("M", quantity = 1L, measurements = matchingLengthWidth.copy(weight = 2.0, height = null)),
            ),
        )

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        with(output.single()) {
            assertThat(itemLength).isEqualTo(2.0)
            assertThat(itemWidth).isEqualTo(3.0)
            assertThat(itemWeight).isNull()
            assertThat(itemHeight).isNull()
            assertThat(itemDistanceUnit).isEqualTo(DistanceUnit.CENTIMETERS)
            assertThat(itemWeightUnit).isEqualTo(MassUnit.KILOGRAMS)
        }
    }

    @Test
    fun `preorderable is true when every option is PREORDER, false when none are, null when mixed`() {
        val allPreorder = productWithSizes(
            listOf(
                size("S", quantity = 1L, orderability = PREORDER),
                size("M", quantity = 1L, orderability = PREORDER),
            ),
        )
        val mixed = productWithSizes(
            listOf(
                size("S", quantity = 1L, orderability = PREORDER),
                size("M", quantity = 1L, orderability = IMMEDIATE),
            ),
        )
        val neither = productWithSizes(
            listOf(
                size("S", quantity = 1L, orderability = IMMEDIATE),
                size("M", quantity = 1L, orderability = IMMEDIATE),
            ),
        )

        assertThat(
            exporter().getPrepackRows(allPreorder, tokensFor(allPreorder, "pc_pack", PUBLISHED), mapOf()).single().preorderable,
        )
            .isTrue()
        assertThat(
            exporter().getPrepackRows(mixed, tokensFor(mixed, "pc_pack", PUBLISHED), mapOf()).single().preorderable,
        )
            .isNull()
        assertThat(
            exporter().getPrepackRows(neither, tokensFor(neither, "pc_pack", PUBLISHED), mapOf()).single().preorderable,
        )
            .isFalse()
    }

    @Test
    fun `keeps shared EUR price even when other currencies disagree`() {
        val sharedEur = moneyOf(11_00L, CurrencyUnit.EUR)
        val product = productWithSizes(
            listOf(
                size(
                    "S",
                    quantity = 1L,
                    usdWholesale = 10_00L,
                    usdRetail = 20_00L,
                    cadWholesale = 9_00L,
                    cadRetail = 18_00L,
                    eurWholesale = 11_00L,
                ),
                size(
                    "M",
                    quantity = 1L,
                    usdWholesale = 20_00L,
                    usdRetail = 40_00L,
                    cadWholesale = 10_00L,
                    cadRetail = 20_00L,
                    eurWholesale = 11_00L,
                ),
            ),
        )

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        with(output.single()) {
            assertThat(wholesalePrice).isNull()
            assertThat(canadianWholesalePrice).isNull()
            assertThat(euWholesalePrice).isEqualTo(sharedEur)
        }
    }

    @Test
    fun `sorts prepack items by the order in product variationMap not the order in input list`() {
        val product = productWithSizes(
            listOf(
                size("L", quantity = 2L),
                size("XS", quantity = 1L),
                size("XL", quantity = 1L),
                size("M", quantity = 3L),
                size("S", quantity = 2L),
            ),
            variationMapOrder = listOf("XS", "S", "M", "L", "XL"),
        )

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        assertThat(output.single().option1Value).isEqualTo("1–2–3–2–1;XS–S–M–L–XL")
    }

    @Test
    fun `sorts multiple prepacks by style name then by smallest size in variation map`() {
        val product = productWithStyleSizes(
            styleVariations = linkedMapOf("Color" to listOf("Silver", "Gold")),
            sizes = listOf("XS", "S", "M", "L", "XL"),
        )
        // Gold/M-L prepack, Silver/XS-S prepack, Gold/S-M prepack
        val tokens = listOf(
            prepackTokens(product, packToken = "pc_goldML", state = PUBLISHED, color = "Gold", sizes = listOf("M" to 1L, "L" to 1L)),
            prepackTokens(product, packToken = "pc_silverXS_S", state = PUBLISHED, color = "Silver", sizes = listOf("XS" to 1L, "S" to 1L)),
            prepackTokens(product, packToken = "pc_goldSM", state = PUBLISHED, color = "Gold", sizes = listOf("S" to 1L, "M" to 1L)),
        ).flatten()

        val output = exporter().getPrepackRows(product, tokens, mapOf())

        assertThat(output.map { it.option1Value to it.option2Value }).containsExactly(
            "Gold" to "1–1;S–M", // style Gold, smallest size S
            "Gold" to "1–1;M–L", // style Gold, smallest size M
            "Silver" to "1–1;XS–S", // style Silver
        )
    }

    @Test
    fun `option status mirrors the collection state`() {
        val product = productWithSizes(listOf("S" to 1L, "M" to 1L))

        val published = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf()).single()
        assertThat(published.optionStatus).isEqualTo(ProductOrOptionStatus.PUBLISHED)
    }

    @Test
    fun `collapses fields only over options in the prepack, not other product options`() {
        // The product has a third size (L) priced differently, but it is left out of the prepack. Field collapsing
        // must aggregate only over the prepack's items (S and M), which agree, so the shared price is kept.
        val product = productWithSizes(
            listOf(
                size("S", quantity = 1L, usdWholesale = 10_00L, usdRetail = 20_00L),
                size("M", quantity = 1L, usdWholesale = 10_00L, usdRetail = 20_00L),
                size("L", quantity = 1L, usdWholesale = 99_00L, usdRetail = 199_00L),
            ),
        )

        val output = exporter()
            .getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED, sizeValues = listOf("S", "M")), mapOf())

        with(output.single()) {
            assertThat(option1Value).isEqualTo("1–1;S–M")
            assertThat(wholesalePrice).isEqualTo(moneyOf(10_00L, CurrencyUnit.USD))
            assertThat(retailPrice).isEqualTo(moneyOf(20_00L, CurrencyUnit.USD))
        }
    }

    @Test
    fun `exports ship-by window and order-by date for a preorder prepack`() {
        val shipDateMillis = 1_700_000_000_000L
        val stopSellingMillis = 1_710_000_000_000L
        val product = productWithSizes(
            listOf(
                size(
                    "S",
                    quantity = 1L,
                    orderability = PREORDER,
                    expectedShipDate = shipDateMillis,
                    expectedShipWindowDays = 5L,
                    stopSellingAt = stopSellingMillis,
                ),
                size(
                    "M",
                    quantity = 1L,
                    orderability = PREORDER,
                    expectedShipDate = shipDateMillis,
                    expectedShipWindowDays = 5L,
                    stopSellingAt = stopSellingMillis,
                ),
            ),
        )

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        with(output.single()) {
            assertThat(preorderable).isTrue()
            assertThat(shipByStartDate).isEqualTo(DateTimes.fromMillis(shipDateMillis))
            assertThat(shipByEndDate).isEqualTo(DateTimes.fromMillis(shipDateMillis).plusDays(5))
            assertThat(orderByDate).isEqualTo(DateTimes.fromMillis(stopSellingMillis))
            // The prepack has a stop-selling date, so it does not stay active past the order-by date.
            assertThat(keepActivePastOrderByDate).isFalse()
        }
    }

    @Test
    fun `keepActivePastOrderByDate is true and orderByDate null when a preorder prepack never stops selling`() {
        val product = productWithSizes(
            listOf(
                size("S", quantity = 1L, orderability = PREORDER, expectedShipDate = 1_700_000_000_000L),
                size("M", quantity = 1L, orderability = PREORDER, expectedShipDate = 1_700_000_000_000L),
            ),
        )

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        with(output.single()) {
            assertThat(keepActivePastOrderByDate).isTrue()
            assertThat(orderByDate).isNull()
        }
    }

    @Test
    fun `collapses ship dates to null when preorder options in the prepack disagree`() {
        val product = productWithSizes(
            listOf(
                size("S", quantity = 1L, orderability = PREORDER, expectedShipDate = 1_700_000_000_000L),
                size("M", quantity = 1L, orderability = PREORDER, expectedShipDate = 1_705_000_000_000L),
            ),
        )

        val output = exporter().getPrepackRows(product, tokensFor(product, "pc_pack", PUBLISHED), mapOf())

        assertThat(output.single().shipByStartDate).isNull()
    }

    @Test
    fun `forwards the custom lead time to the product level conversion`() {
        val product = productWithSizes(listOf("S" to 1L))
        val customLeadTime = CustomLeadTimeBounds(lowerBoundDays = 4L, upperBoundDays = 7L)
        val converter = mockk<ProductToProductOrOptionDataConverter>()
        every { converter.convertProduct(product, customLeadTime) } returns
            ProductOrOptionData(customLeadTimeRange = CustomLeadTimeRange.FOUR_TO_SEVEN_DAYS)

        val output = exporter(converter).getPrepackRows(
            product = product,
            prepackItems = tokensFor(product, "pc_pack", PUBLISHED),
            combinedAvailableQuantitiesByToken = mapOf(),
            customLeadTime = customLeadTime,
        )

        assertThat(output.single().customLeadTimeRange).isEqualTo(CustomLeadTimeRange.FOUR_TO_SEVEN_DAYS)
    }

    // The product-level data the converter would return for the product. Tests pass non-null values to verify that
    // getPrepackRows overwrites them with the prepack-collapsed values rather than letting product-level data leak through.
    private fun exporter(productLevelData: ProductOrOptionData = ProductOrOptionData()): BulkPrepackExporter {
        val converter = mockk<ProductToProductOrOptionDataConverter>()
        every { converter.convertProduct(any(), any()) } returns productLevelData
        return exporter(converter)
    }

    private fun exporter(converter: ProductToProductOrOptionDataConverter): BulkPrepackExporter {
        val provider = mockk<ProductVariationOptionNamesProvider>()
        every { provider.get() } returns fakeOptionNames()
        return BulkPrepackExporter(provider, converter)
    }

    private fun fakeOptionNames(): ProductVariationOptionNames = ProductVariationOptionNames(
        bulkUploaderMultipleOptionSuffix = "|Multiple",
        bulkUploaderSizeOptionName = "size",
        bulkUploaderPrepackOptionName = "Size|Prepack",
        bulkUploaderMultipleSizeOptionName = "Size|Multiple",
        bulkUploaderPrepackMultiple = "Size|Prepack|Multiple",
        bulkUploaderMultiplePrepack = "Size|Multiple|Prepack",
        reservedOptionNames = setOf(
            "Size|Prepack",
            "Size|Prepack|Multiple",
            "Size|Multiple|Prepack",
        ),
        sizeOptionNames = setOf("size", "Size|Prepack", "Size|Multiple", "Size|Prepack|Multiple"),
    )

    private data class SizeSpec(
        val sizeValue: String,
        val quantity: Long,
        val usdWholesale: Long? = null,
        val usdRetail: Long? = null,
        val cadWholesale: Long? = null,
        val cadRetail: Long? = null,
        val eurWholesale: Long? = null,
        val sku: String? = null,
        val image: Image? = null,
        val measurements: Measurements? = null,
        val orderability: ProductOption.OrderabilityType? = null,
        val expectedShipDate: Long? = null,
        val expectedShipWindowDays: Long? = null,
        val stopSellingAt: Long? = null,
    )

    private fun size(
        sizeValue: String,
        quantity: Long,
        usdWholesale: Long? = null,
        usdRetail: Long? = null,
        cadWholesale: Long? = null,
        cadRetail: Long? = null,
        eurWholesale: Long? = null,
        sku: String? = null,
        image: Image? = null,
        measurements: Measurements? = null,
        orderability: ProductOption.OrderabilityType? = null,
        expectedShipDate: Long? = null,
        expectedShipWindowDays: Long? = null,
        stopSellingAt: Long? = null,
    ): SizeSpec = SizeSpec(
        sizeValue = sizeValue,
        quantity = quantity,
        usdWholesale = usdWholesale,
        usdRetail = usdRetail,
        cadWholesale = cadWholesale,
        cadRetail = cadRetail,
        eurWholesale = eurWholesale,
        sku = sku,
        image = image,
        measurements = measurements,
        orderability = orderability,
        expectedShipDate = expectedShipDate,
        expectedShipWindowDays = expectedShipWindowDays,
        stopSellingAt = stopSellingAt,
    )

    @JvmName("productWithSimpleSizes")
    private fun productWithSizes(
        sizes: List<Pair<String, Long>>,
        variationMapOrder: List<String>? = null,
    ): Product = productWithSizes(sizes.map { size(it.first, quantity = it.second) }, variationMapOrder)

    @JvmName("productWithSpecs")
    private fun productWithSizes(
        sizes: List<SizeSpec>,
        variationMapOrder: List<String>? = null,
    ): Product {
        val ordering = variationMapOrder ?: sizes.map { it.sizeValue }
        val product = Product(
            token = "p_test",
            brandToken = "b_test",
            variationMap = ProductVariationMap(
                entries = listOf(ProductVariationMap.Entry(name = "Size", values = ordering)),
            ),
            options = sizes.map { spec ->
                ProductOption(
                    token = "po_${spec.sizeValue}",
                    variations = listOf(ProductVariation("Size", spec.sizeValue)),
                    brandCode = spec.sku,
                    images = listOfNotNull(spec.image),
                    measurements = spec.measurements,
                    orderabilityType = spec.orderability,
                    expectedShipDate = spec.expectedShipDate,
                    expectedShipWindowDays = spec.expectedShipWindowDays,
                    stopSellingAt = spec.stopSellingAt,
                    prices = listOfNotNull(
                        priceOrNull(USA, CurrencyUnit.USD, spec.usdWholesale, spec.usdRetail),
                        priceOrNull(CAN, CurrencyUnit.CAD, spec.cadWholesale, spec.cadRetail),
                        eurWholesaleOrNull(spec.eurWholesale),
                    ),
                )
            },
        )
        for (spec in sizes) sizeQuantitiesByValue[product to spec.sizeValue] = spec.quantity
        return product
    }

    private fun priceOrNull(
        country: ISO3166Alpha3,
        currency: CurrencyUnit,
        wholesale: Long?,
        retail: Long?,
    ): ProductOption.Price? {
        if (wholesale == null && retail == null) return null
        return ProductOption.Price(
            geoConstraint = GeoConstraint(country = country),
            wholesalePrice = wholesale?.let { moneyOf(it, currency) },
            retailPrice = retail?.let { moneyOf(it, currency) },
        )
    }

    private fun eurWholesaleOrNull(amount: Long?): ProductOption.Price? = amount?.let { eurWholesale ->
        ProductOption.Price(
            geoConstraint = GeoConstraint(countryGroup = EUROPEAN_UNION),
            wholesalePrice = moneyOf(eurWholesale, CurrencyUnit.EUR),
        )
    }

    private fun productWithStyleSizes(
        styleVariations: LinkedHashMap<String, List<String>>,
        sizes: List<String>,
    ): Product {
        val styleEntries = styleVariations.map { (name, values) ->
            ProductVariationMap.Entry(name = name, values = values)
        }
        val sizeEntry = ProductVariationMap.Entry(name = "Size", values = sizes)

        val styleCombos = styleVariations.values.fold(listOf(listOf<Pair<String, String>>())) { acc, values ->
            acc.flatMap { combo ->
                values.map { value -> combo + (styleVariations.keys.elementAt(combo.size) to value) }
            }
        }

        val options = styleCombos.flatMap { combo ->
            sizes.map { sizeValue ->
                ProductOption(
                    token = "po_${combo.joinToString("_") { it.second }}_$sizeValue",
                    variations = combo.map { ProductVariation(it.first, it.second) } +
                        ProductVariation("Size", sizeValue),
                )
            }
        }

        return Product(
            token = "p_test",
            brandToken = "b_test",
            variationMap = ProductVariationMap(entries = styleEntries + sizeEntry),
            options = options,
        )
    }

    private fun tokensFor(
        product: Product,
        packToken: String,
        state: State,
        // When provided, only the listed sizes are placed in the prepack, leaving the product's other options outside
        // the collection. This lets tests verify that field collapsing aggregates only over the prepack's items.
        sizeValues: List<String>? = null,
    ): List<PrepackItemOfProduct> = product.options.filter { option ->
        sizeValues == null || option.variations.single { it.name == "Size" }.value_ in sizeValues
    }.map { option ->
        val sizeValue = option.variations.single { it.name == "Size" }.value_
        // Match each option's prepack-item quantity to the size's index+1 in the product.options list
        // unless the test wires a specific quantity via the SizeSpec list passed to productWithSizes,
        // which is what `sizeQuantitiesByValue` looks up.
        val quantity = sizeQuantitiesByValue[product to sizeValue]
            ?: error("No quantity declared for size $sizeValue on ${product.token}")
        PrepackItemOfProduct(
            state = state,
            prepackToken = packToken.toToken(),
            optionToken = option.token!!.toToken(),
            quantity = quantity,
        )
    }

    private val sizeQuantitiesByValue: MutableMap<Pair<Product, String?>, Long> = mutableMapOf()

    private fun prepackTokens(
        product: Product,
        packToken: String,
        state: State,
        color: String,
        sizes: List<Pair<String, Long>>,
    ): List<PrepackItemOfProduct> = sizes.map { (sizeValue, quantity) ->
        val option = product.options.single { opt ->
            opt.variations.any { it.name == "Color" && it.value_ == color } &&
                opt.variations.any { it.name == "Size" && it.value_ == sizeValue }
        }
        PrepackItemOfProduct(
            state = state,
            prepackToken = packToken.toToken(),
            optionToken = option.token!!.toToken(),
            quantity = quantity,
        )
    }
}
