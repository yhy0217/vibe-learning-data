package com.faire.product_detail_page

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.filterInactiveOptions
import com.faire.core.protos.filterPreorderOptions
import com.faire.core.protos.isOpenSizing
import com.faire.core.protos.isPrePack
import com.faire.core.protos.isProductOrderabilityMixed
import com.faire.product_detail_page.LayoutProductToProductConverter.toProductProto
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.data.TaxonomyType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.products.PromotedType
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_1"
private const val BRAND_TOKEN = "b_1"
private const val RED_SMALL = "po_red_s"
private const val RED_MEDIUM = "po_red_m"
private const val BLUE_SMALL = "po_blue_s"
private const val BLUE_MEDIUM = "po_blue_m"

private val USA_TESTER_PRICE = ProductTesterPrice(
    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
    testerPrice = FaireMoney(amountCents = 500L, currency = "USD"),
)
private val GBR_TESTER_PRICE = ProductTesterPrice(
    geoConstraint = GeoConstraint(country = Country.GBR.iso3166alpha3),
    testerPrice = FaireMoney(amountCents = 400L, currency = "GBP"),
)

private data class OptionSpec(
    val token: String,
    val color: String,
    val size: String,
    val state: Product.State,
    val lifecycleState: Product.LifecycleState,
    val orderabilityType: ProductOption.OrderabilityType,
)

private val OPTION_SPECS = listOf(
    OptionSpec(
        token = RED_SMALL,
        color = "Red",
        size = "S",
        state = Product.State.FOR_SALE,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
    ),
    OptionSpec(
        token = RED_MEDIUM,
        color = "Red",
        size = "M",
        state = Product.State.FOR_SALE,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        orderabilityType = ProductOption.OrderabilityType.PREORDER,
    ),
    OptionSpec(
        token = BLUE_SMALL,
        color = "Blue",
        size = "S",
        state = Product.State.SALES_PAUSED,
        lifecycleState = Product.LifecycleState.PUBLISHED,
        orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
    ),
    OptionSpec(
        token = BLUE_MEDIUM,
        color = "Blue",
        size = "M",
        state = Product.State.FOR_SALE,
        lifecycleState = Product.LifecycleState.UNPUBLISHED,
        orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
    ),
)

private fun variation(name: String, value: String, type: ProductVariationType): ProductVariation {
    return ProductVariation(name = name, value_ = value, type = type)
}

private fun entryValue(value: String): ProductVariationMap.Entry.Value {
    return ProductVariationMap.Entry.Value(value_ = value)
}

private fun sizeAndColorVariationMap(sizes: List<String> = listOf("S", "M")): ProductVariationMap {
    return ProductVariationMap(
        entries = listOf(
            ProductVariationMap.Entry(
                name = "Size",
                type = ProductVariationType.SIZE,
                entryValues = sizes.map { entryValue(it) },
            ),
            ProductVariationMap.Entry(
                name = "Color",
                type = ProductVariationType.COLOR,
                entryValues = listOf(entryValue("Red"), entryValue("Blue")),
            ),
        ),
    )
}

private fun expectedStyleGroups(sellingMethod: Product.SellingMethod): Map<String, Product.OptionTokenList> {
    return mapOf(
        "Red" to Product.OptionTokenList(
            optionTokens = listOf(RED_SMALL, RED_MEDIUM),
            sellingMethod = sellingMethod,
            styleVariations = listOf(variation(name = "Color", value = "Red", type = ProductVariationType.COLOR)),
        ),
        "Blue" to Product.OptionTokenList(
            optionTokens = listOf(BLUE_SMALL, BLUE_MEDIUM),
            sellingMethod = sellingMethod,
            styleVariations = listOf(variation(name = "Color", value = "Blue", type = ProductVariationType.COLOR)),
        ),
    )
}

private val OPTION_MEASUREMENTS = Measurements(
    massUnit = MassUnit.GRAMS,
    weight = 250.0,
    distanceUnit = DistanceUnit.CENTIMETERS,
    length = 10.0,
    width = 4.0,
    height = 2.0,
)

private fun OptionSpec.toVariations(): List<ProductVariation> = listOf(
    variation(name = "Color", value = color, type = ProductVariationType.COLOR),
    variation(name = "Size", value = size, type = ProductVariationType.SIZE),
)

private fun OptionSpec.toLayoutProductOption(): LayoutProductOption {
    return LayoutProductOption(
        token = token,
        brandToken = BRAND_TOKEN,
        productToken = PRODUCT_TOKEN,
        state = state,
        lifecycleState = lifecycleState,
        brandCode = "${color.uppercase()}-$size",
        images = listOf(Image(token = "img_${token.removePrefix("po_")}")),
        type = ProductOption.Type.REGULAR,
        version = 11L,
        orderabilityType = orderabilityType,
        expectedShipDate = 1_640_000_000_000L,
        expectedShipWindowDays = 21L,
        variations = toVariations(),
        prices = listOf(
            ProductOption.Price(
                wholesalePrice = FaireMoney(amountCents = 1_000L, currency = "USD"),
                retailPrice = FaireMoney(amountCents = 2_000L, currency = "USD"),
            ),
        ),
        soldInPrePacks = false,
        unitCountPerCartItem = 1L,
        id = 99L,
        availableUnits = 12L,
        measurements = OPTION_MEASUREMENTS,
        name = "$color $size",
        hasTesters = true,
        brandAvailability = Product.BrandAvailability.IN_STOCK,
        gtin = "00012345678905",
        tariffCode = "6109.10.0012",
        caseMeasurements = OPTION_MEASUREMENTS,
        stopSellingAt = 1_650_000_000_000L,
        idempotenceToken = "idem_$token",
        backorderedUntilDate = 1_660_000_000_000L,
    )
}

/** The [ProductOption] the monolith builds for the same option, restricted to the fields the shared helpers read. */
private fun OptionSpec.toMonolithProductOption(): ProductOption {
    return ProductOption(
        token = token,
        brandToken = BRAND_TOKEN,
        productToken = PRODUCT_TOKEN,
        state = state,
        lifecycleState = lifecycleState,
        type = ProductOption.Type.REGULAR,
        orderabilityType = orderabilityType,
        soldInPrePacks = false,
        variations = toVariations(),
    )
}

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutProductToProductConverterTest {

    private val orderabilityCounts = ProductOrderabilityCounts(
        preorderableOptionsCount = 1L,
        immediatelyOrderableOptionsCount = 3L,
    )

    @Test
    fun `toProductProto maps every LayoutProduct field that has a Product counterpart`() {
        with(layoutProduct().toProductProto(orderabilityCounts)) {
            assertThat(token).isEqualTo(PRODUCT_TOKEN)
            assertThat(brandToken).isEqualTo(BRAND_TOKEN)
            assertThat(originalBrandName).isEqualTo("Brand Name")
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(name).isEqualTo("Product Name")
            assertThat(description).isEqualTo("Product description")
            assertThat(machineTranslatedEnglishName).isEqualTo("Machine Translated Name")
            assertThat(machineTranslatedEnglishDescription).isEqualTo("Machine translated description")
            assertThat(makerBestSeller).isTrue()
            assertThat(images).containsExactly(Image(token = "img_1", url = "https://cdn.faire.com/img_1"))
            assertThat(version).isEqualTo(7L)
            assertThat(createdAt).isEqualTo(1_600_000_000_000L)
            assertThat(hasPrePacksAvailable).isTrue()
            assertThat(taxonomyType).isEqualTo(TaxonomyType(token = "tt_1", name = "Dresses"))
            assertThat(firstPurchasableAt).isEqualTo(1_610_000_000_000L)
            assertThat(variationMap).isEqualTo(sizeAndColorVariationMap())
            assertThat(hasMixedShipDates).isTrue()
            assertThat(allowSalesWhenOutOfStock).isTrue()
            assertThat(expectedShipDate).isEqualTo(1_620_000_000_000L)
            assertThat(expectedShipWindowDays).isEqualTo(14L)
            assertThat(perStyleMinOrderQuantity).isEqualTo(3L)
            assertThat(isPromoted).isTrue()
            assertThat(promotedBy).containsExactly(PromotedType.ADS)
            assertThat(preorderable).isTrue()
            assertThat(unitMultiplier).isEqualTo(2L)
            assertThat(minOrderQuantity).isEqualTo(4L)
            assertThat(madeInCountry).isEqualTo("USA")
            assertThat(nonReturnableReason).isEqualTo(Product.NonReturnableReason.HOLIDAY)
            assertThat(orderByDate).isEqualTo(1_630_000_000_000L)
            assertThat(testerPrices).containsExactly(USA_TESTER_PRICE, GBR_TESTER_PRICE)
            assertThat(customizations).containsExactly(ProductCustomization(token = "pcust_1", active = true))
            assertThat(productOrderabilityCounts).isEqualTo(orderabilityCounts)
            assertThat(options.map { it.token })
                .containsExactly(RED_SMALL, RED_MEDIUM, BLUE_SMALL, BLUE_MEDIUM)
        }
    }

    @Test
    fun `toProductProto maps every LayoutProductOption field that has a ProductOption counterpart`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts)

        with(converted.options.single { it.token == RED_SMALL }) {
            assertThat(brandToken).isEqualTo(BRAND_TOKEN)
            assertThat(productToken).isEqualTo(PRODUCT_TOKEN)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(brandCode).isEqualTo("RED-S")
            assertThat(images).containsExactly(Image(token = "img_red_s"))
            assertThat(type).isEqualTo(ProductOption.Type.REGULAR)
            assertThat(version).isEqualTo(11L)
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
            assertThat(expectedShipDate).isEqualTo(1_640_000_000_000L)
            assertThat(expectedShipWindowDays).isEqualTo(21L)
            assertThat(variations).containsExactly(
                variation(name = "Size", value = "S", type = ProductVariationType.SIZE),
                variation(name = "Color", value = "Red", type = ProductVariationType.COLOR),
            )
            assertThat(prices).containsExactly(
                ProductOption.Price(
                    wholesalePrice = FaireMoney(amountCents = 1_000L, currency = "USD"),
                    retailPrice = FaireMoney(amountCents = 2_000L, currency = "USD"),
                ),
            )
            assertThat(soldInPrePacks).isFalse()
            assertThat(unitCountPerCartItem).isEqualTo(1L)
            assertThat(id).isEqualTo(99L)
            assertThat(availableUnits).isEqualTo(12L)
            assertThat(name).isEqualTo("Red S")
            assertThat(hasTesters).isTrue()
            assertThat(brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
            assertThat(gtin).isEqualTo("00012345678905")
            assertThat(tariffCode).isEqualTo("6109.10.0012")
            assertThat(caseMeasurements).isEqualTo(OPTION_MEASUREMENTS)
            assertThat(stopSellingAt).isEqualTo(1_650_000_000_000L)
            assertThat(idempotenceToken).isEqualTo("idem_$RED_SMALL")
            assertThat(backorderedUntilDate).isEqualTo(1_660_000_000_000L)
        }
    }

    @Test
    fun `toProductProto copies the product unitMultiplier and minOrderQuantity onto every option`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts)

        assertThat(converted.options.map { it.unitMultiplier }).containsOnly(2L)
        assertThat(converted.options.map { it.minOrderQuantity }).containsOnly(4L)
    }

    @Test
    fun `toProductProto joins the option variation values into the displayName in variation map order`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts)

        assertThat(converted.options.single { it.token == RED_SMALL }.displayName).isEqualTo("S / Red")
    }

    @Test
    fun `toProductProto matches option variations to the variation map ignoring case and surrounding spaces`() {
        val option = layoutOptions().first().copy(
            variations = listOf(
                variation(name = " color ", value = "Red", type = ProductVariationType.COLOR),
                variation(name = "SIZE", value = "S", type = ProductVariationType.SIZE),
            ),
        )

        val converted = layoutProduct(options = listOf(option)).toProductProto(orderabilityCounts)

        assertThat(converted.options.single().displayName).isEqualTo("S / Red")
    }

    @Test
    fun `toProductProto gives an option without variations an empty displayName`() {
        val defaultOption = layoutOptions().first().copy(variations = listOf())

        val converted = layoutProduct(options = listOf(defaultOption)).toProductProto(orderabilityCounts)

        assertThat(converted.options.single().displayName).isEmpty()
    }

    @Test
    fun `toProductProto marks only soft-deleted options as deleted`() {
        val options = layoutOptions().map { option ->
            if (option.token == RED_SMALL) option.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED) else option
        }

        val converted = layoutProduct(options = options).toProductProto(orderabilityCounts)

        assertThat(converted.options.filter { it.deleted == true }.map { it.token }).containsExactly(RED_SMALL)
        assertThat(converted.options.map { it.deleted }).doesNotContainNull()
    }

    @Test
    fun `toProductProto defaults unitCountPerCartItem to one when the replicated option leaves it unset`() {
        val options = layoutOptions().map { it.copy(unitCountPerCartItem = null) }

        val converted = layoutProduct(options = options).toProductProto(orderabilityCounts)

        assertThat(converted.options.map { it.unitCountPerCartItem }).containsOnly(1L)
    }

    @Test
    fun `toProductProto keeps a replicated unitCountPerCartItem other than one`() {
        val options = layoutOptions().map { it.copy(unitCountPerCartItem = 6L) }

        val converted = layoutProduct(options = options).toProductProto(orderabilityCounts)

        assertThat(converted.options.map { it.unitCountPerCartItem }).containsOnly(6L)
    }

    @Test
    fun `toProductProto leaves testerPromoPrice null because Layout has no source for it`() {
        assertThat(layoutProduct().toProductProto(orderabilityCounts).testerPromoPrice).isNull()
    }

    @Test
    fun `toProductProto sets the product tester price to the USA tester price`() {
        with(layoutProduct().toProductProto(orderabilityCounts)) {
            assertThat(testerPrice).isEqualTo(USA_TESTER_PRICE.testerPrice)
            assertThat(testerPriceCents).isEqualTo(500L)
        }
    }

    @Test
    fun `toProductProto leaves the tester price null when the product has no USA tester price`() {
        val converted = layoutProduct(testerPrices = listOf(GBR_TESTER_PRICE)).toProductProto(orderabilityCounts)

        assertThat(converted.testerPrice).isNull()
        assertThat(converted.testerPriceCents).isNull()
        assertThat(converted.options.map { it.testerPrice }).containsOnlyNulls()
    }

    @Test
    fun `toProductProto gives the USA tester price only to options that have testers`() {
        val options = layoutOptions().map { option ->
            if (option.token == RED_SMALL) option.copy(hasTesters = false) else option
        }

        val converted = layoutProduct(options = options).toProductProto(orderabilityCounts)

        with(converted.options.single { it.token == RED_SMALL }) {
            assertThat(testerPrice).isNull()
            assertThat(testerPriceCents).isNull()
        }
        with(converted.options.single { it.token == BLUE_SMALL }) {
            assertThat(testerPrice).isEqualTo(USA_TESTER_PRICE.testerPrice)
            assertThat(testerPriceCents).isEqualTo(500L)
        }
    }

    @Test
    fun `toProductProto leaves the max option prices null like the monolith toWire output`() {
        with(layoutProduct().toProductProto(orderabilityCounts)) {
            assertThat(maxOptionWholesalePrice).isNull()
            assertThat(maxOptionRetailPrice).isNull()
        }
    }

    @Test
    fun `isProductOrderabilityMixed agrees with the monolith Product when both counts are non-zero`() {
        assertMixedOrderabilityParity(preorderable = 2L, immediatelyOrderable = 3L, expected = true)
    }

    @Test
    fun `isProductOrderabilityMixed agrees with the monolith Product when the preorderable count is zero`() {
        assertMixedOrderabilityParity(preorderable = 0L, immediatelyOrderable = 3L, expected = false)
    }

    @Test
    fun `isProductOrderabilityMixed agrees with the monolith Product when the immediate count is zero`() {
        assertMixedOrderabilityParity(preorderable = 2L, immediatelyOrderable = 0L, expected = false)
    }

    @Test
    fun `isProductOrderabilityMixed agrees with the monolith Product when both counts are zero`() {
        assertMixedOrderabilityParity(preorderable = 0L, immediatelyOrderable = 0L, expected = false)
    }

    @Test
    fun `isProductOrderabilityMixed reports mixed orderability for absent counts on both protos`() {
        assertThat(layoutProduct().toProductProto(orderabilityCounts = null).isProductOrderabilityMixed())
            .isTrue()
            .isEqualTo(monolithProduct(orderabilityCounts = null).isProductOrderabilityMixed())
    }

    @Test
    fun `toProductProto carries zero orderability counts through instead of dropping the field`() {
        val counts = ProductOrderabilityCounts(
            preorderableOptionsCount = 0L,
            immediatelyOrderableOptionsCount = 0L,
        )

        with(layoutProduct().toProductProto(counts)) {
            assertThat(productOrderabilityCounts?.preorderableOptionsCount).isEqualTo(0L)
            assertThat(productOrderabilityCounts?.immediatelyOrderableOptionsCount).isEqualTo(0L)
        }
    }

    @Test
    fun `toProductProto reports mixed ship dates when a sales-paused option has no ship date like the monolith`() {
        val preorderOnlyCounts = ProductOrderabilityCounts(
            preorderableOptionsCount = 1L,
            immediatelyOrderableOptionsCount = 0L,
        )
        val options = layoutOptions()
            .filter { it.token == RED_MEDIUM || it.token == BLUE_SMALL }
            .map { option ->
                if (option.token == BLUE_SMALL) {
                    option.copy(expectedShipDate = null, expectedShipWindowDays = null)
                } else {
                    option
                }
            }

        val converted = layoutProduct(options = options)
            .copy(hasMixedShipDates = false)
            .toProductProto(preorderOnlyCounts)

        assertThat(converted.hasMixedShipDates).isTrue()
    }

    @Test
    fun `toProductProto reports no mixed ship dates when every option shares one ship window`() {
        val preorderOnlyCounts = ProductOrderabilityCounts(
            preorderableOptionsCount = 4L,
            immediatelyOrderableOptionsCount = 0L,
        )

        val converted = layoutProduct().toProductProto(preorderOnlyCounts)

        assertThat(converted.hasMixedShipDates).isFalse()
    }

    @Test
    fun `toProductProto reports no mixed ship dates for a product that is not preorderable`() {
        val options = layoutOptions().map { option ->
            if (option.token == BLUE_SMALL) option.copy(expectedShipDate = null) else option
        }

        val converted = layoutProduct(options = options)
            .copy(preorderable = false)
            .toProductProto(orderabilityCounts)

        assertThat(converted.hasMixedShipDates).isFalse()
    }

    @Test
    fun `isOpenSizing does not throw when perStyleMinOrderQuantity is absent on the LayoutProduct`() {
        val converted = layoutProduct(perStyleMinOrderQuantity = null).toProductProto(orderabilityCounts)

        assertThatCode { converted.isOpenSizing() }.doesNotThrowAnyException()
        with(converted) {
            assertThat(perStyleMinOrderQuantity).isEqualTo(0L)
            assertThat(isOpenSizing()).isFalse()
        }
    }

    @Test
    fun `isOpenSizing agrees with the monolith Product when perStyleMinOrderQuantity is set`() {
        assertThat(layoutProduct().toProductProto(orderabilityCounts).isOpenSizing())
            .isTrue()
            .isEqualTo(monolithProduct(orderabilityCounts).isOpenSizing())
    }

    @Test
    fun `toProductProto derives the styleGroups the monolith computes at toWire time`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts)

        assertThat(converted.styleGroups).isEqualTo(expectedStyleGroups(Product.SellingMethod.PER_STYLE_MOQ))
    }

    @Test
    fun `toProductProto derives no styleGroups when the product has no size variation`() {
        val colorOnlyVariationMap = ProductVariationMap(
            entries = listOf(
                ProductVariationMap.Entry(
                    name = "Color",
                    type = ProductVariationType.COLOR,
                    entryValues = listOf(entryValue("Red"), entryValue("Blue")),
                ),
            ),
        )

        val converted = layoutProduct(variationMap = colorOnlyVariationMap).toProductProto(orderabilityCounts)

        assertThat(converted.styleGroups).isEmpty()
    }

    @Test
    fun `toProductProto derives a PREPACK selling method for every style sold in prepacks`() {
        val prepackOptions = layoutOptions().map { it.copy(soldInPrePacks = true) }

        val converted = layoutProduct(options = prepackOptions).toProductProto(orderabilityCounts)

        assertThat(converted.styleGroups).isEqualTo(expectedStyleGroups(Product.SellingMethod.PREPACK))
    }

    @Test
    fun `toProductProto derives a PREPACK selling method only for the style sold in prepacks`() {
        val prepackOptions = layoutOptions().map { option ->
            if (option.token == RED_SMALL) option.copy(soldInPrePacks = true) else option
        }

        with(layoutProduct(options = prepackOptions).toProductProto(orderabilityCounts).styleGroups) {
            assertThat(getValue("Red").sellingMethod).isEqualTo(Product.SellingMethod.PREPACK)
            assertThat(getValue("Blue").sellingMethod).isEqualTo(Product.SellingMethod.PER_STYLE_MOQ)
        }
    }

    @Test
    fun `toProductProto derives a CASE selling method when the product is neither open sizing nor prepack`() {
        val converted = layoutProduct(perStyleMinOrderQuantity = 0L).toProductProto(orderabilityCounts)

        assertThat(converted.styleGroups).isEqualTo(expectedStyleGroups(Product.SellingMethod.CASE))
    }

    @Test
    fun `toProductProto sorts style group option tokens by the size variation order`() {
        val converted = layoutProduct(variationMap = sizeAndColorVariationMap(sizes = listOf("M", "S")))
            .toProductProto(orderabilityCounts)

        with(converted.styleGroups) {
            assertThat(getValue("Red").optionTokens).containsExactly(RED_MEDIUM, RED_SMALL)
            assertThat(getValue("Blue").optionTokens).containsExactly(BLUE_MEDIUM, BLUE_SMALL)
        }
    }

    @Test
    fun `carries replicated option measurements onto the monolith ProductOption`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts)

        assertThat(converted.options).isNotEmpty()
        assertThat(converted.options.map { it.measurements }).allMatch { it == OPTION_MEASUREMENTS }
    }

    @Test
    fun `filterInactiveOptions agrees with the monolith Product when backordered options are excluded`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts)
            .filterInactiveOptions(includeBackordered = false)
        val monolith = monolithProduct(orderabilityCounts).filterInactiveOptions(includeBackordered = false)

        assertThat(converted.options.map { it.token }).containsExactly(RED_SMALL, RED_MEDIUM)
        assertThat(converted.options.map { it.token }).isEqualTo(monolith.options.map { it.token })
        with(converted.styleGroups) {
            assertThat(getValue("Red").optionTokens).containsExactly(RED_SMALL, RED_MEDIUM)
            assertThat(getValue("Blue").optionTokens).isEmpty()
        }
    }

    @Test
    fun `filterInactiveOptions agrees with the monolith Product when backordered options are included`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts)
            .filterInactiveOptions(includeBackordered = true)
        val monolith = monolithProduct(orderabilityCounts).filterInactiveOptions(includeBackordered = true)

        assertThat(converted.options.map { it.token }).containsExactly(RED_SMALL, RED_MEDIUM, BLUE_SMALL)
        assertThat(converted.options.map { it.token }).isEqualTo(monolith.options.map { it.token })
        assertThat(converted.styleGroups.getValue("Blue").optionTokens).containsExactly(BLUE_SMALL)
    }

    @Test
    fun `filterPreorderOptions agrees with the monolith Product`() {
        val converted = layoutProduct().toProductProto(orderabilityCounts).filterPreorderOptions()
        val monolith = monolithProduct(orderabilityCounts).filterPreorderOptions()

        assertThat(converted.options.map { it.token }).containsExactly(RED_SMALL, BLUE_SMALL, BLUE_MEDIUM)
        assertThat(converted.options.map { it.token }).isEqualTo(monolith.options.map { it.token })
        with(converted.styleGroups) {
            assertThat(getValue("Red").optionTokens).containsExactly(RED_SMALL)
            assertThat(getValue("Blue").optionTokens).containsExactly(BLUE_SMALL, BLUE_MEDIUM)
        }
    }

    @Test
    fun `isPrePack agrees with the monolith Product when no option is a prepack`() {
        assertThat(layoutProduct().toProductProto(orderabilityCounts).isPrePack())
            .isFalse()
            .isEqualTo(monolithProduct(orderabilityCounts).isPrePack())
    }

    @Test
    fun `isPrePack agrees with the monolith Product when an option is a prepack`() {
        val prepackOptions = layoutOptions().map { option ->
            if (option.token == RED_SMALL) option.copy(type = ProductOption.Type.PRE_PACK) else option
        }
        val monolith = monolithProduct(orderabilityCounts).let { product ->
            product.copy(
                options = product.options.map { option ->
                    if (option.token == RED_SMALL) option.copy(type = ProductOption.Type.PRE_PACK) else option
                },
            )
        }

        assertThat(layoutProduct(options = prepackOptions).toProductProto(orderabilityCounts).isPrePack())
            .isTrue()
            .isEqualTo(monolith.isPrePack())
    }

    private fun assertMixedOrderabilityParity(
        preorderable: Long,
        immediatelyOrderable: Long,
        expected: Boolean,
    ) {
        val counts = ProductOrderabilityCounts(
            preorderableOptionsCount = preorderable,
            immediatelyOrderableOptionsCount = immediatelyOrderable,
        )

        assertThat(layoutProduct().toProductProto(counts).isProductOrderabilityMixed())
            .isEqualTo(expected)
            .isEqualTo(monolithProduct(counts).isProductOrderabilityMixed())
    }

    private fun layoutOptions(): List<LayoutProductOption> = OPTION_SPECS.map { it.toLayoutProductOption() }

    private fun layoutProduct(
        perStyleMinOrderQuantity: Long? = 3L,
        variationMap: ProductVariationMap = sizeAndColorVariationMap(),
        options: List<LayoutProductOption> = layoutOptions(),
        testerPrices: List<ProductTesterPrice> = listOf(USA_TESTER_PRICE, GBR_TESTER_PRICE),
    ): LayoutProduct {
        return LayoutProduct(
            token = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
            originalBrandName = "Brand Name",
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            name = "Product Name",
            description = "Product description",
            machineTranslatedEnglishName = "Machine Translated Name",
            machineTranslatedEnglishDescription = "Machine translated description",
            makerBestSeller = true,
            optionTokens = options.mapNotNull { it.token },
            images = listOf(Image(token = "img_1", url = "https://cdn.faire.com/img_1")),
            version = 7L,
            createdAt = 1_600_000_000_000L,
            hasPrePacksAvailable = true,
            taxonomyType = TaxonomyType(token = "tt_1", name = "Dresses"),
            taxonomyTypeToken = "tt_1",
            firstPurchasableAt = 1_610_000_000_000L,
            variationMap = variationMap,
            hasMixedShipDates = true,
            allowSalesWhenOutOfStock = true,
            expectedShipDate = 1_620_000_000_000L,
            expectedShipWindowDays = 14L,
            perStyleMinOrderQuantity = perStyleMinOrderQuantity,
            isPromoted = true,
            promotedBy = listOf(PromotedType.ADS),
            preorderable = true,
            unitMultiplier = 2L,
            minOrderQuantity = 4L,
            hasActiveCustomizations = true,
            madeInCountry = "USA",
            nonReturnableReason = Product.NonReturnableReason.HOLIDAY,
            orderByDate = 1_630_000_000_000L,
            testerPrices = testerPrices,
            customizations = listOf(ProductCustomization(token = "pcust_1", active = true)),
            options = options,
        )
    }

    /**
     * The [Product] the monolith's `DbCatalogProduct#toWireImpl` builds for the same product, restricted to the fields
     * the shared `core-products` helpers read. Hand-built rather than derived from the converter so that a converter
     * regression cannot move the parity reference along with it.
     */
    private fun monolithProduct(orderabilityCounts: ProductOrderabilityCounts?): Product {
        return Product(
            token = PRODUCT_TOKEN,
            brandToken = BRAND_TOKEN,
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variationMap = sizeAndColorVariationMap(),
            perStyleMinOrderQuantity = 3L,
            productOrderabilityCounts = orderabilityCounts,
            options = OPTION_SPECS.map { it.toMonolithProductOption() },
            styleGroups = expectedStyleGroups(Product.SellingMethod.PER_STYLE_MOQ),
        )
    }
}
