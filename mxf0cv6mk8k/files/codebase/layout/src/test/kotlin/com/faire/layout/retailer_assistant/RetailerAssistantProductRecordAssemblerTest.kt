package com.faire.layout.retailer_assistant

import com.faire.badges.data_providers.ProductBISignalsDynamoBackedDataProvider.ProductBISignalsEntry
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.LocalizedProductDataProvider.LocalizedData
import com.faire.layout.retailer_assistant.RetailerAssistantOptionPricer.OptionPrices
import com.faire.layout.retailer_assistant.RetailerAssistantOptionPricer.ProductPricing
import com.faire.layout.retailer_assistant.RetailerAssistantPriceRangeCalculator.PriceRanges
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver.EffectiveLeadTime
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.data.DayMonthYear
import com.faire.proto.data.DayMonthYearPeriod
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Int64Range
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.MoneyRange
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RetailerAssistantProduct
import com.faire.proto.data.TaxonomyType
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MUG_IMAGE_URL = "https://cdn.example/mug.jpg"
private const val CREATED_AT_MILLIS = 1_700_000_000_000L

private val JUNE_3_TO_7 = DayMonthYearPeriod(
    startDayAt = DayMonthYear(day = 3, month = 6, year = 2026),
    endDayAt = DayMonthYear(day = 7, month = 6, year = 2026),
)

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductRecordAssemblerTest {
    private val brand = LayoutBrand(
        token = "b_brand",
        active = true,
        name = "Brand Co",
        basedInCountry = "CAN",
        madeInCountry = "USA",
        shipsFromCountry = "FRA",
        leadTimeDays = 7,
        lowerBoundLeadTimeDays = 3,
        upperBoundLeadTimeDays = 7,
    )
    private val product = LayoutProduct(
        token = "p_product",
        brandToken = brand.token,
        machineTranslatedEnglishName = "Stoneware mug",
        machineTranslatedEnglishDescription = "A hand-thrown mug.",
        lifecycleState = Product.LifecycleState.PUBLISHED,
        minOrderQuantity = 2,
        perStyleMinOrderQuantity = 6,
        createdAt = CREATED_AT_MILLIS,
    )
    private val options = (1..25).map { index ->
        ProductOption(
            token = "po_$index",
            name = "Option $index",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            availableUnits = if (index == 1) 0 else 10,
            unitCountPerCartItem = 1,
        )
    }
    private val ranges = PriceRanges(
        wholesalePriceRange = MoneyRange(lowerBound = usd(500), upperBound = usd(800)),
        wholesalePromoPriceRange = MoneyRange(lowerBound = usd(450), upperBound = usd(720)),
        inStockWholesalePriceRange = MoneyRange(lowerBound = usd(600), upperBound = usd(800)),
        inStockWholesalePromoPriceRange = MoneyRange(lowerBound = usd(540), upperBound = usd(720)),
        discountBps = 1_000,
        retailPriceRange = MoneyRange(lowerBound = usd(1_000), upperBound = usd(1_600)),
        estimatedMarginBpsRange = Int64Range(lowerBound = 5_500, upperBound = 5_600),
        minOrderableUnits = 2,
        minOrderableAmount = usd(900),
    )
    private val promoPrice = ItemPromoPrice(discountedItemPrice = usd(450), discountBps = 1_000)
    private val pricing = ProductPricing(
        optionPricesByToken = mapOf(
            "po_2".toToken<PRODUCT_OPTION>() to OptionPrices(
                wholesalePrice = usd(500),
                wholesalePromoPrice = promoPrice,
                retailPrice = usd(1_000),
                estimatedMarginBps = 5_500,
            ),
        ),
        ranges = ranges,
    )

    @Test
    fun `assembles product fields with ranges, counts, and option prices`() {
        val result = toProduct(maxOptionsPerProduct = 20)

        with(result) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(basic!!.name).isEqualTo("Stoneware mug")
            assertThat(basic!!.brandName).isEqualTo("Brand Co")
            assertThat(basic!!.madeInCountry).isEqualTo(ISO3166Alpha3.USA)
            assertThat(basic!!.brandBasedInCountry).isEqualTo(ISO3166Alpha3.CAN)
            assertThat(basic!!.createdAtMillis).isEqualTo(CREATED_AT_MILLIS)
            assertThat(basic!!.brandShipsFromCountry).isEqualTo(ISO3166Alpha3.FRA)
            assertThat(ordering!!.minOrderQuantity).isEqualTo(2L)
            assertThat(ordering!!.perStyleMinOrderQuantity).isEqualTo(6L)
            assertThat(ordering!!.leadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 3, upperBound = 7))
            assertThat(wholesalePriceRange).isEqualTo(ranges.wholesalePriceRange)
            assertThat(wholesalePromoPriceRange).isEqualTo(ranges.wholesalePromoPriceRange)
            assertThat(inStockWholesalePriceRange).isEqualTo(ranges.inStockWholesalePriceRange)
            assertThat(inStockWholesalePromoPriceRange).isEqualTo(ranges.inStockWholesalePromoPriceRange)
            assertThat(discountBps).isEqualTo(1_000L)
            assertThat(retailPriceRange).isEqualTo(ranges.retailPriceRange)
            assertThat(estimatedMarginBpsRange).isEqualTo(ranges.estimatedMarginBpsRange)
            assertThat(minOrderableUnits).isEqualTo(2L)
            assertThat(minOrderableAmount).isEqualTo(usd(900))
            assertThat(optionCount).isEqualTo(25L)
            assertThat(inStockOptionCount).isEqualTo(24L)
            assertThat(hasPrePacksAvailable).isFalse()
            assertThat(categoryPathIdentifier).isEqualTo("home|kitchen")
            assertThat(options).hasSize(20)
            assertThat(options[1]).isEqualTo(
                RetailerAssistantProduct.Option(
                    productOptionToken = "po_2",
                    name = "Option 2",
                    wholesalePrice = usd(500),
                    wholesalePromoPrice = promoPrice,
                    retailPrice = usd(1_000),
                    estimatedMarginBps = 5_500,
                    unitCountPerCartItem = 1,
                    inStock = true,
                    availableUnits = 10,
                    minOrderQuantity = 2,
                    preorderable = false,
                ),
            )
        }
    }

    @Test
    fun `uses the taxonomy type from the input`() {
        val taxonomyType = TaxonomyType(token = "tt_mugs", name = "Tazas")

        val result = toProduct(maxOptionsPerProduct = 0, taxonomyType = taxonomyType)

        assertThat(result.basic!!.taxonomyType).isEqualTo(taxonomyType)
    }

    @Test
    fun `prefers the product's made-in country over the brand's`() {
        val result = toProduct(maxOptionsPerProduct = 0, product = product.copy(madeInCountry = "PRT"))

        assertThat(result.basic!!.madeInCountry).isEqualTo(ISO3166Alpha3.PRT)
    }

    @Test
    fun `leaves countries unset when the codes are blank or unrecognized`() {
        val blank = toProduct(
            maxOptionsPerProduct = 0,
            brand = brand.copy(madeInCountry = "", basedInCountry = "", shipsFromCountry = ""),
        )
        val unrecognized = toProduct(
            maxOptionsPerProduct = 0,
            product = product.copy(madeInCountry = "Portugal"),
            brand = brand.copy(shipsFromCountry = "France"),
        )

        with(blank.basic!!) {
            assertThat(madeInCountry).isNull()
            assertThat(brandBasedInCountry).isNull()
            assertThat(brandShipsFromCountry).isNull()
        }
        with(unrecognized.basic!!) {
            assertThat(madeInCountry).isNull()
            assertThat(brandShipsFromCountry).isNull()
        }
    }

    @Test
    fun `omits options but keeps counts and ranges when the option cap is zero`() {
        val result = toProduct(maxOptionsPerProduct = 0)

        with(result) {
            assertThat(options).isEmpty()
            assertThat(optionCount).isEqualTo(25L)
            assertThat(wholesalePriceRange).isEqualTo(ranges.wholesalePriceRange)
            assertThat(inStockWholesalePriceRange).isEqualTo(ranges.inStockWholesalePriceRange)
            assertThat(inStockWholesalePromoPriceRange).isEqualTo(ranges.inStockWholesalePromoPriceRange)
        }
    }

    @Test
    fun `sets option preorderable across in-stock, preorder, and out-of-stock options`() {
        val inStockOption = ProductOption(
            token = "po_in_stock",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            availableUnits = 5,
        )
        val preorderOption = ProductOption(
            token = "po_preorder",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            availableUnits = 0,
        )
        val soldOutOption = ProductOption(
            token = "po_sold_out",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            availableUnits = 0,
        )
        val pausedPreorderOption = ProductOption(
            token = "po_paused_preorder",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.SALES_PAUSED,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            availableUnits = 0,
        )

        val result = toProduct(
            maxOptionsPerProduct = 20,
            options = listOf(inStockOption, preorderOption, soldOutOption, pausedPreorderOption),
        )

        with(result) {
            assertThat(optionCount).isEqualTo(4L)
            assertThat(inStockOptionCount).isEqualTo(2L)
            assertThat(preorderableOptionCount).isEqualTo(1L)
            assertThat(options.associate { it.productOptionToken to (it.inStock to it.preorderable) }).isEqualTo(
                mapOf(
                    "po_in_stock" to (true to false),
                    "po_preorder" to (true to true),
                    "po_sold_out" to (false to false),
                    "po_paused_preorder" to (false to true),
                ),
            )
        }
    }

    @Test
    fun `leaves ranges and order minimums unset when no option is priced`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            pricing = ProductPricing(optionPricesByToken = mapOf(), ranges = null),
        )

        with(result) {
            assertThat(wholesalePriceRange).isNull()
            assertThat(wholesalePromoPriceRange).isNull()
            assertThat(inStockWholesalePriceRange).isNull()
            assertThat(inStockWholesalePromoPriceRange).isNull()
            assertThat(discountBps).isNull()
            assertThat(retailPriceRange).isNull()
            assertThat(estimatedMarginBpsRange).isNull()
            assertThat(minOrderableUnits).isNull()
            assertThat(minOrderableAmount).isNull()
        }
    }

    @Test
    fun `keeps the per-style minimum and gives prepack options their own minimum when the product has prepacks`() {
        val prepack = ProductOption(
            token = "po_prepack",
            type = ProductOption.Type.PRE_PACK,
            state = Product.State.FOR_SALE,
            unitCountPerCartItem = 6,
            unitMultiplier = 1,
            minOrderQuantity = 1,
        )
        val result = toProduct(maxOptionsPerProduct = 30, options = options + prepack)

        assertThat(result.hasPrePacksAvailable).isTrue()
        assertThat(result.ordering!!.perStyleMinOrderQuantity).isEqualTo(6L)
        assertThat(result.options.last().minOrderQuantity).isEqualTo(1L)
        assertThat(result.options.first().minOrderQuantity).isEqualTo(2L)
    }

    @Test
    fun `prefers localized text and uses the resolved lead time`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            localizedData = LocalizedData(name = "Tasse en grès", description = "Une tasse."),
            leadTime = EffectiveLeadTime(
                lowerBoundLeadTimeDays = 10,
                upperBoundLeadTimeDays = 14,
                leadTimeDays = 14,
            ),
        )

        with(result.basic!!) {
            assertThat(name).isEqualTo("Tasse en grès")
            assertThat(description).isEqualTo("Une tasse.")
        }
        assertThat(result.ordering!!.leadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 10, upperBound = 14))
    }

    @Test
    fun `falls back to original name and description when localized and machine-translated text are blank`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            product = product.copy(
                name = "Original mug",
                description = "Original description.",
                machineTranslatedEnglishName = "  ",
                machineTranslatedEnglishDescription = "",
            ),
            localizedData = LocalizedData(name = " ", description = "\t"),
        )

        with(result.basic!!) {
            assertThat(name).isEqualTo("Original mug")
            assertThat(description).isEqualTo("Original description.")
        }
    }

    @Test
    fun `leaves name and description unset when every candidate text is blank`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            product = product.copy(
                name = " ",
                description = "\n",
                machineTranslatedEnglishName = "",
                machineTranslatedEnglishDescription = "  ",
            ),
            localizedData = LocalizedData(name = "", description = " "),
        )

        with(result.basic!!) {
            assertThat(name).isNull()
            assertThat(description).isNull()
        }
    }

    @Test
    fun `fills both lead time ends from a lone observed bound`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            leadTime = EffectiveLeadTime(
                lowerBoundLeadTimeDays = null,
                upperBoundLeadTimeDays = 7,
                leadTimeDays = 7,
            ),
        )

        assertThat(result.ordering!!.leadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 7, upperBound = 7))
    }

    @Test
    fun `falls back to the self-reported lead time when no observed bound is set`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            leadTime = EffectiveLeadTime(
                lowerBoundLeadTimeDays = null,
                upperBoundLeadTimeDays = null,
                leadTimeDays = 12,
            ),
        )

        assertThat(result.ordering!!.leadTimeDaysRange).isEqualTo(Int64Range(lowerBound = 12, upperBound = 12))
    }

    @Test
    fun `leaves the lead time unset when the brand has no lead time`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            leadTime = EffectiveLeadTime(
                lowerBoundLeadTimeDays = null,
                upperBoundLeadTimeDays = null,
                leadTimeDays = null,
            ),
        )

        assertThat(result.ordering!!.leadTimeDaysRange).isNull()
    }

    @Test
    fun `carries first-order free returns and the delivery estimate`() {
        val deliveryEstimate = RetailerAssistantProduct.DeliveryEstimate(estimatedGetByDateRange = JUNE_3_TO_7)
        val result = toProduct(
            maxOptionsPerProduct = 0,
            freeReturnsOnFirstOrder = true,
            deliveryEstimate = deliveryEstimate,
        )

        assertThat(result.freeReturnsOnFirstOrder).isTrue()
        assertThat(result.deliveryEstimate).isEqualTo(deliveryEstimate)
    }

    @Test
    fun `carries the preorder ship window`() {
        val result = toProduct(maxOptionsPerProduct = 0, preorderShipWindow = JUNE_3_TO_7)

        assertThat(result.ordering!!.preorderShipWindow).isEqualTo(JUNE_3_TO_7)
    }

    @Test
    fun `sends the primary image's dimensions only when they are positive`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            product = product.copy(images = listOf(Image(url = MUG_IMAGE_URL, width = 0, height = 400))),
        )

        assertThat(result.basic!!.primaryImage).isEqualTo(Image(url = MUG_IMAGE_URL, height = 400))
    }

    @Test
    fun `keeps only positive measurements that have a unit`() {
        val measured = options[1].copy(
            measurements = Measurements(
                massUnit = MassUnit.GRAMS,
                weight = 350.0,
                distanceUnit = DistanceUnit.CENTIMETERS,
                length = 0.0,
                width = 9.0,
                height = -1.0,
            ),
        )

        val result = optionMeasurements(measured)

        assertThat(result).isEqualTo(
            Measurements(massUnit = MassUnit.GRAMS, weight = 350.0, distanceUnit = DistanceUnit.CENTIMETERS, width = 9.0),
        )
    }

    @Test
    fun `omits measurements with no positive value that has a unit`() {
        val unitless = options[1].copy(measurements = Measurements(weight = 350.0, length = 9.0))
        val unknownUnits = options[1].copy(
            measurements = Measurements(
                massUnit = MassUnit.MASS_UNIT_UNKNOWN,
                weight = 350.0,
                distanceUnit = DistanceUnit.DISTANCE_UNIT_UNKNOWN,
                length = 9.0,
            ),
        )
        val nonPositive = options[1].copy(
            measurements = Measurements(massUnit = MassUnit.GRAMS, weight = 0.0),
        )

        assertThat(optionMeasurements(unitless)).isNull()
        assertThat(optionMeasurements(unknownUnits)).isNull()
        assertThat(optionMeasurements(nonPositive)).isNull()
    }

    @Test
    fun `maps bestseller badges and BI signals into performance when provided`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            badgeTypes = listOf(BadgeType.FAIRE_BESTSELLER, BadgeType.BRAND_BESTSELLER, BadgeType.SHOPIFY_BESTSELLER),
            biSignals = ProductBISignalsEntry(
                isTrending = true,
                bestsellerStoreGroups = listOf("Gifts, Crafts & Stationery", "Apparel & Fashion"),
            ),
        )

        assertThat(result.performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = true,
                isBrandBestSeller = true,
                isTrending = true,
                bestsellerStoreGroups = listOf("Gifts, Crafts & Stationery", "Apparel & Fashion"),
            ),
        )
    }

    @Test
    fun `maps only FAIRE_BESTSELLER and BRAND_BESTSELLER badges and ignores legacy variants`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            badgeTypes = listOf(
                BadgeType.FAIRE_BESTSELLER_V2_1,
                BadgeType.BRAND_BESTSELLER_V2_2,
                BadgeType.SHOPIFY_BESTSELLER,
            ),
            biSignals = ProductBISignalsEntry(isTrending = false, bestsellerStoreGroups = listOf()),
        )

        assertThat(result.performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = false,
                bestsellerStoreGroups = listOf(),
            ),
        )
    }

    @Test
    fun `strips blank and unmapped entries and deduplicates bestsellerStoreGroups in order`() {
        val cleaned = toProduct(
            maxOptionsPerProduct = 0,
            badgeTypes = listOf(),
            biSignals = ProductBISignalsEntry(
                isTrending = true,
                bestsellerStoreGroups = listOf(
                    "",
                    "   ",
                    "(Unmapped/General)",
                    " (unmapped/general) ",
                    " Gifts, Crafts & Stationery ",
                    "Apparel & Fashion",
                    "Gifts, Crafts & Stationery",
                ),
            ),
        )
        val allUnmapped = toProduct(
            maxOptionsPerProduct = 0,
            badgeTypes = listOf(),
            biSignals = ProductBISignalsEntry(
                isTrending = false,
                bestsellerStoreGroups = listOf("", "   ", "(Unmapped/General)", " (unmapped/general) "),
            ),
        )

        assertThat(cleaned.performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = true,
                bestsellerStoreGroups = listOf("Gifts, Crafts & Stationery", "Apparel & Fashion"),
            ),
        )
        assertThat(allUnmapped.performance).isEqualTo(
            RetailerAssistantProduct.Performance(
                isFaireBestSeller = false,
                isBrandBestSeller = false,
                isTrending = false,
                bestsellerStoreGroups = listOf(),
            ),
        )
    }

    @Test
    fun `leaves BI fields unset while preserving badge fields when biSignals is null`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            badgeTypes = listOf(BadgeType.FAIRE_BESTSELLER),
            biSignals = null,
        )

        with(result.performance!!) {
            assertThat(isFaireBestSeller).isTrue()
            assertThat(isBrandBestSeller).isFalse()
            assertThat(isTrending).isNull()
            assertThat(bestsellerStoreGroups).isEmpty()
        }
    }

    @Test
    fun `leaves badge fields unset while preserving BI fields when badgeTypes is null`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            badgeTypes = null,
            biSignals = ProductBISignalsEntry(
                isTrending = true,
                bestsellerStoreGroups = listOf("Gifts, Crafts & Stationery"),
            ),
        )

        with(result.performance!!) {
            assertThat(isFaireBestSeller).isNull()
            assertThat(isBrandBestSeller).isNull()
            assertThat(isTrending).isTrue()
            assertThat(bestsellerStoreGroups).containsExactly("Gifts, Crafts & Stationery")
        }
    }

    @Test
    fun `leaves performance unset when both badgeTypes and biSignals are null`() {
        val result = toProduct(
            maxOptionsPerProduct = 0,
            badgeTypes = null,
            biSignals = null,
        )

        assertThat(result.performance).isNull()
    }

    private fun optionMeasurements(option: ProductOption): Measurements? {
        return toProduct(maxOptionsPerProduct = 1, options = listOf(option)).options.single().measurements
    }

    private fun toProduct(
        maxOptionsPerProduct: Int,
        product: LayoutProduct = this.product,
        options: List<ProductOption> = this.options,
        brand: LayoutBrand = this.brand,
        localizedData: LocalizedData? = null,
        taxonomyType: TaxonomyType? = null,
        pricing: ProductPricing = this.pricing,
        leadTime: EffectiveLeadTime = EffectiveLeadTime(
            lowerBoundLeadTimeDays = 3,
            upperBoundLeadTimeDays = 7,
            leadTimeDays = 7,
        ),
        preorderShipWindow: DayMonthYearPeriod? = null,
        freeReturnsOnFirstOrder: Boolean = false,
        deliveryEstimate: RetailerAssistantProduct.DeliveryEstimate = RetailerAssistantProduct.DeliveryEstimate(),
        badgeTypes: List<BadgeType>? = null,
        biSignals: ProductBISignalsEntry? = null,
    ): RetailerAssistantProduct {
        return RetailerAssistantProductRecordAssembler.toProduct(
            pageProduct = RetailerAssistantPageProduct(product = product, options = options),
            brand = brand,
            localizedData = localizedData,
            taxonomyType = taxonomyType,
            attributes = listOf(),
            categoryPathIdentifier = "home|kitchen",
            pricing = pricing,
            leadTime = leadTime,
            preorderShipWindow = preorderShipWindow,
            maxOptionsPerProduct = maxOptionsPerProduct,
            freeReturnsOnFirstOrder = freeReturnsOnFirstOrder,
            deliveryEstimate = deliveryEstimate,
            badgeTypes = badgeTypes,
            biSignals = biSignals,
        )
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")
}
