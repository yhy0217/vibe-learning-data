package com.faire.carts.producers

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.carts.BrandCartFixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartBrandFixture
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.CartBrandStatsCalculator
import com.faire.carts.v2.PreorderMinimumGroupingLoader
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.PER_SHIP_DATE
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping.WITH_ATS_ORDERS
import com.faire.test.asserts.containsExactly
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandStatsProducerTest {
    private val brandMinimumsRetailer = BrandMinimumsRetailer(
        token = Token.generate<TokenType.RETAILER>(),
        orderMinimumOverrides = listOf(),
        country = Country.USA,
        state = LegacyStateOrProvince.CA,
        lastOrderAt = null,
        prioritizeReorderMin = false,
    )
    private val cartBrandStatsCalculator = mockk<CartBrandStatsCalculator>()
    private val preorderMinimumGroupingLoader = mockk<PreorderMinimumGroupingLoader> {
        every { load(any()) } answers { firstArg<Collection<Token<BRAND>>>().associateWith { WITH_ATS_ORDERS } }
    }
    private val producer = BrandStatsProducer(cartBrandStatsCalculator, preorderMinimumGroupingLoader)

    @Test
    fun `producer returns empty map when no brand carts exist`() {
        val result = producer.produces(
            brandCarts = listOf(),
            cartBrands = mapOf(),
            minimumOrderAmountByBrandToken = mapOf(),
            brandProductPromoPriceCalculator = null,
            currencyUnit = CurrencyUnit.USD,
            brandMinimumsRetailer = brandMinimumsRetailer,
            blockedBrands = setOf(),
            brandRestrictions = mapOf(),
            inactiveShipmentTimes = InactiveShipmentTimes(lastModifiedAtByBrand = mapOf()),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `producer returns brand stats when brand carts exist`() {
        val brandToken1 = Token.generate<BRAND>()
        val brandToken2 = Token.generate<BRAND>()

        val brandCart1 = BrandCartFixture.create(brandToken = brandToken1)
        val brandCart2 = BrandCartFixture.create(brandToken = brandToken2)

        val cartBrand1 = CartBrandFixture.create(token = brandToken1, name = "Brand One")
        val cartBrand2 = CartBrandFixture.create(token = brandToken2, name = "Brand Two")

        val minimumsByBrand = mapOf(
            brandToken1 to moneyOf(100_00L, "USD"),
            brandToken2 to moneyOf(200_00L, "USD"),
        )

        val brandStats1 = BrandStatsFixture.create(brandToken = brandToken1, brandName = cartBrand1.name)

        val brandStats2 = BrandStatsFixture.create(
            brandToken = brandToken2,
            brandName = cartBrand2.name,
            minimumAmount = moneyOf(200_00L, "USD"),
            maximumAmount = moneyOf(2000_00L, "USD"),
            availableToShipTotal = moneyOf(150_00L, "USD"),
            itemTotal = moneyOf(250_00L, "USD"),
            originalItemTotal = moneyOf(260_00L, "USD"),
            amountBelowMinimum = moneyOf(0L, "USD"),
            amountOverMaximum = moneyOf(0L, "USD"),
            brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
        )

        val mockBrandProductPromoPriceCalculator = mockk<BrandProductPromoPriceCalculator>()
        every {
            preorderMinimumGroupingLoader.load(listOf(brandToken1, brandToken2))
        } returns mapOf(brandToken1 to PER_SHIP_DATE, brandToken2 to WITH_ATS_ORDERS)

        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartBrand1.toBrandStatsBrand(preorderMinimumGrouping = PER_SHIP_DATE),
                brandCart = brandCart1,
                productPromoPriceCalculator = mockBrandProductPromoPriceCalculator,
                currency = CurrencyUnit.USD,
                minimumAmountByBrandToken = minimumsByBrand,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        } returns brandStats1

        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartBrand2.toBrandStatsBrand(preorderMinimumGrouping = WITH_ATS_ORDERS),
                brandCart = brandCart2,
                productPromoPriceCalculator = mockBrandProductPromoPriceCalculator,
                currency = CurrencyUnit.USD,
                minimumAmountByBrandToken = minimumsByBrand,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        } returns brandStats2

        val result = producer.produces(
            brandCarts = listOf(brandCart1, brandCart2),
            cartBrands = mapOf(brandToken1 to cartBrand1, brandToken2 to cartBrand2),
            minimumOrderAmountByBrandToken = minimumsByBrand,
            brandProductPromoPriceCalculator = mockBrandProductPromoPriceCalculator,
            currencyUnit = CurrencyUnit.USD,
            brandMinimumsRetailer = brandMinimumsRetailer,
            blockedBrands = setOf(),
            brandRestrictions = mapOf(),
            inactiveShipmentTimes = InactiveShipmentTimes(lastModifiedAtByBrand = mapOf()),
        )

        assertThat(result).containsExactly(
            brandToken1 to brandStats1,
            brandToken2 to brandStats2,
        )
    }

    @Test
    fun `producer handles null brand product promo price calculator`() {
        val brandToken = Token.generate<BRAND>()
        val brandCart = BrandCartFixture.create(brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken, name = "Test Brand")
        val minimumsByBrand = mapOf(brandToken to moneyOf(100_00L, "USD"))

        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandName = "Test Brand")

        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartBrand.toBrandStatsBrand(preorderMinimumGrouping = WITH_ATS_ORDERS),
                brandCart = brandCart,
                productPromoPriceCalculator = null,
                currency = CurrencyUnit.USD,
                minimumAmountByBrandToken = minimumsByBrand,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
            )
        } returns brandStats

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            minimumOrderAmountByBrandToken = minimumsByBrand,
            brandProductPromoPriceCalculator = null,
            currencyUnit = CurrencyUnit.USD,
            brandMinimumsRetailer = brandMinimumsRetailer,
            blockedBrands = setOf(),
            brandRestrictions = mapOf(),
            inactiveShipmentTimes = InactiveShipmentTimes(lastModifiedAtByBrand = mapOf()),
        )

        assertThat(result).containsExactly(brandToken to brandStats)
    }

    @Test
    fun `producer passes each brand its own inactive shipment times`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val brandCart = BrandCartFixture.create(brandToken = brandToken)
        val cartBrand = CartBrandFixture.create(token = brandToken, name = "Test Brand")
        val minimumsByBrand = mapOf(brandToken to moneyOf(100_00L, "USD"))
        val brandTimes = mapOf(BrandCartShipmentKey(isPreorder = false, shipDate = null) to 1_000L)
        val otherBrandTimes = mapOf(BrandCartShipmentKey(isPreorder = false, shipDate = null) to 2_000L)

        val brandStats = BrandStatsFixture.create(brandToken = brandToken, brandName = "Test Brand")

        every {
            cartBrandStatsCalculator.getBrandStats(
                retailer = brandMinimumsRetailer,
                brand = cartBrand.toBrandStatsBrand(preorderMinimumGrouping = WITH_ATS_ORDERS),
                brandCart = brandCart,
                productPromoPriceCalculator = null,
                currency = CurrencyUnit.USD,
                minimumAmountByBrandToken = minimumsByBrand,
                blockedBrands = setOf(),
                brandRestrictions = setOf(),
                inactiveLastModifiedAtByShipmentKey = brandTimes,
            )
        } returns brandStats

        val result = producer.produces(
            brandCarts = listOf(brandCart),
            cartBrands = mapOf(brandToken to cartBrand),
            minimumOrderAmountByBrandToken = minimumsByBrand,
            brandProductPromoPriceCalculator = null,
            currencyUnit = CurrencyUnit.USD,
            brandMinimumsRetailer = brandMinimumsRetailer,
            blockedBrands = setOf(),
            brandRestrictions = mapOf(),
            inactiveShipmentTimes = InactiveShipmentTimes(
                lastModifiedAtByBrand = mapOf(brandToken to brandTimes, otherBrandToken to otherBrandTimes),
            ),
        )

        assertThat(result).containsExactly(brandToken to brandStats)
    }
}
