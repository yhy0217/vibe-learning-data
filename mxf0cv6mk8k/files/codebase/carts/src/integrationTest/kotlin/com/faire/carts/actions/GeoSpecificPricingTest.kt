package com.faire.carts.actions

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GeoSpecificPricingTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    private data class Params(
        val currencyUnit: CurrencyUnit,
        val country: Country,
        val countryGroup: CountryGroup?,
        val expectedItemPriceUsd: Long,
    )

    private val scenarios = mapOf(
        "USD" to Params(CurrencyUnit.USD, Country.USA, null, 10_00L),
        "CAD" to Params(CurrencyUnit.CAD, Country.CAN, null, 7_00L),
        "GBP" to Params(CurrencyUnit.GBP, Country.GBR, null, 14_00L),
        "EUR" to Params(CurrencyUnit.EUR, Country.NLD, CountryGroup.EUROPEAN_UNION, 12_50L),
    )

    @ParameterizedTest
    @ValueSource(strings = ["USD", "CAD", "GBP", "EUR"])
    fun `geo-specific pricing and minimum works properly`(
        currency: String,
    ) {
        val scenario = scenarios.getValue(currency)

        val brand = brandBuilderProvider.get()
            .setFirstOrderMinimumAmountCents(scenario.expectedItemPriceUsd * 5 + 100_00L)
            .setReorderMinimumAmountCents(scenario.expectedItemPriceUsd * 5)
            .setCurrency(scenario.currencyUnit)
            .setBasedIn(Country.USA)
            .build()

        val productWithoutLocalPrice = productBuilderProvider.get()
            .setUnitMultiplier(10)
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(25_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    ),
                ),
            )
            .build(brand)

        val retailerGeoConstraint = when (scenario.countryGroup) {
            null -> GeoConstraint(country = scenario.country.iso3166alpha3)
            else -> GeoConstraint(countryGroup = scenario.countryGroup)
        }

        val localPrices = if (retailerGeoConstraint == GeoConstraints.USA_GEOCONSTRAINT) {
            listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(10_00L, scenario.currencyUnit),
                    retailPrice = moneyOf(20_00L, scenario.currencyUnit),
                    geoConstraint = retailerGeoConstraint,
                ),
            )
        } else {
            listOf(
                ProductOption.Price(
                    wholesalePrice = moneyOf(15_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(25_00L, CurrencyUnit.USD),
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                ),
                ProductOption.Price(
                    wholesalePrice = moneyOf(10_00L, scenario.currencyUnit),
                    retailPrice = moneyOf(20_00L, scenario.currencyUnit),
                    geoConstraint = retailerGeoConstraint,
                ),
            )
        }
        val productWithLocalPrice = productBuilderProvider.get()
            .setUnitMultiplier(5)
            .setPrices(localPrices)
            .build(brand)

        val retailerUser = retailerUserTesterFactory.create(
            country = scenario.country,
            currency = scenario.currencyUnit,
        )

        with(retailerUser.addToCart(productWithLocalPrice).brandCarts.single()) {
            assertThat(state).isEqualTo(BrandCartV2.State.BELOW_MINIMUM)
        }

        with(retailerUser.addToCart(productWithoutLocalPrice).brandCarts.single()) {
            assertThat(state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        }

        retailerUser.checkoutCart(listOf(brand.token))

        // Create a 2nd order with only the local-priced product. This should only need to cross the reorder minimum.
        with(retailerUser.addToCart(productWithLocalPrice).brandCarts.single()) {
            assertThat(state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        }
    }
}
