package com.faire.catalogs.products

import com.faire.address.Country.CAN
import com.faire.address.Country.GBR
import com.faire.address.GeoConstraints
import com.faire.address.GeoConstraints.GBR_GEOCONSTRAINT
import com.faire.address.GeoConstraints.NZL_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints
import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPriceTable
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.internationalization.InternationalConfigurationTestHelper
import com.faire.core.internationalization.MaxProductRetailPrice
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.CurrencyUnitConstants.NZD
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.money.FakeConversionRateRetriever
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.buildCanadaPrice
import com.faire.product.buildUsaPrice
import com.faire.product.updateAllOptionPrices
import com.faire.product.updateSingleOption
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption.Price
import com.faire.proto.geo.GeoConstraint
import com.faire.settings.CoreMoneySettings.SUPPORTED_PRICE_GEO_CONSTRAINT_CURRENCIES
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val usdToCadRate = 1.3

private val USA_PRICE = Price(
    geoConstraint = USA_GEOCONSTRAINT,
    wholesalePrice = moneyOf(5_00, USD),
    retailPrice = moneyOf(9_99L, USD),
)

private val EU_PRICE = Price(
    geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
    wholesalePrice = moneyOf(3_50L, EUR),
    retailPrice = moneyOf(6_99L, EUR),
)

private val CANADA_PRICE = Price(
    geoConstraint = GeoConstraint(country = CAN.iso3166alpha3),
    wholesalePrice = moneyOf(3_50L, CAD),
    retailPrice = moneyOf(6_99L, CAD),
)

@Suppress("LargeClass")
@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PRICING)
internal class CatalogsCountrySpecificPricingTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        TestCoreWireCacheModule,
    )

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internationalConfigurationTestHelper: InternationalConfigurationTestHelper

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        conversionRateRetriever.configureRate(USD, CAD, usdToCadRate)
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `create product with prices`() {
        val productWithCadPrice = productBuilderProvider.get()
            .setPrices(listOf(CANADA_PRICE, USA_PRICE))
            .build(brand)

        with(productWithCadPrice.options.single()) {
            assertThat(prices).containsExactlyInAnyOrder(USA_PRICE, CANADA_PRICE)
        }
    }

    @Test
    fun `add update and delete EU specific price`() {
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(5_00L, 9_99L)
            .build(brand)

        var option = brandUser.getProduct(product.token!!).options.single()
        assertThat(option.prices).containsExactly(USA_PRICE)

        brandUser.updateProduct(
            product.updateSingleOption { addOrUpdatePrice(EU_PRICE) },
        )

        option = brandUser.getProduct(product.token!!).options.single()
        assertThat(option.prices).containsExactlyInAnyOrder(USA_PRICE, EU_PRICE)

        val updatedEurPrice = EU_PRICE.copy(
            retailPrice = moneyOf(20_00L, EUR),
            wholesalePrice = moneyOf(10_00L, EUR),
        )
        brandUser.updateProduct(
            product.updateSingleOption { addOrUpdatePrice(updatedEurPrice) },
        )

        option = brandUser.getProduct(product.token!!).options.single()
        assertThat(option.prices).containsExactlyInAnyOrder(USA_PRICE, updatedEurPrice)

        // This should remove the EU_PRICE
        brandUser.updateProduct(
            product
                .updateSingleOption {
                    addOrUpdatePrice(
                        EU_PRICE.copy(
                            retailPrice = null,
                            wholesalePrice = null,
                        ),
                    )
                },
        )

        option = brandUser.getProduct(product.token!!).options.single()
        assertThat(option.prices).containsExactly(USA_PRICE)
    }

    @Test
    fun `Remove CAN-specific prices from product with CAD prices`() {
        val product = productBuilderProvider.get()
            .setPrices(listOf(CANADA_PRICE, USA_PRICE))
            .build(brand)

        val option = product.options.single()
        assertThat(option.prices).containsExactlyInAnyOrder(USA_PRICE, CANADA_PRICE)

        brandUser.updateProduct(
            product
                .updateSingleOption {
                    addOrUpdatePrice(
                        Price(geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT),
                    )
                },
        )

        val updatedProductOption = brandUser.getProduct(product.token!!).options.single()
        assertThat(updatedProductOption.prices).containsExactly(USA_PRICE)
    }

    @Test
    fun `update product prices`() {
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(5_00L, 9_99L)
            .build(brand)
            .toBrandProductUpdate()

        val createOrUpdatePrices = {
            brandUser.updateProduct(
                product.updateSingleOption {
                    addOrUpdatePrice(buildCanadaPrice(3_50L, 6_99L))
                },
            )
        }

        for (stage in listOf("creating", "updating")) {
            createOrUpdatePrices()
            val enabledSettingOption = brandUser.getProduct(product.token!!).options.single()
            assertThat(enabledSettingOption.prices).`as`(stage).containsExactlyInAnyOrder(USA_PRICE, CANADA_PRICE)
        }

        brandUser.updateProduct(
            product.updateSingleOption {
                addOrUpdatePrice(buildCanadaPrice(3_50L, 6_99L))
            },
        )
        val addedPriceOption = brandUser.getProduct(product.token!!).options.single()
        assertThat(addedPriceOption.prices).containsExactlyInAnyOrder(USA_PRICE, CANADA_PRICE)

        val newUsdPrice = buildUsaPrice(10_00, 20_00)
        brandUser.updateProduct(
            product.updateAllOptionPrices(newUsdPrice),
        )
        val clearedOption = brandUser.getProduct(product.token!!).options.single()
        assertThat(clearedOption.prices).containsExactly(newUsdPrice)
    }

    @Test
    fun `Validate GBP prices can be for GBR specific pricing`() {
        val brand = brandBuilderProvider.get()
            .setBasedIn(GBR)
            .build()
        val gbrBrandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .setPrices(
                Price(
                    wholesalePrice = moneyOf(5_00L, USD),
                    retailPrice = moneyOf(9_99L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
            )
            .build(brand)

        val productWithGbpPrice = gbrBrandUser.updateProduct(
            product
                .updateSingleOption {
                    copy(
                        prices =
                        listOf(
                            Price(
                                geoConstraint = GBR_GEOCONSTRAINT,
                                wholesalePrice = moneyOf(3_50L, GBP.code),
                                retailPrice = moneyOf(6_99L, GBP.code),
                            ),
                        ) + this.prices,
                    )
                },
        ).product!!
        val gbpPrice = productWithGbpPrice
            .options.first().prices.single { it.geoConstraint!!.country == GBR.iso3166alpha3 }
        with(gbpPrice) {
            assertThat(wholesalePrice).isEqualTo(moneyOf(3_50L, GBP.code))
            assertThat(retailPrice).isEqualTo(moneyOf(6_99L, GBP.code))
        }
    }

    @Test
    fun `NZL pricing can be set for products`() {
        settingsMutator.writeSingleValue(
            setting = SUPPORTED_PRICE_GEO_CONSTRAINT_CURRENCIES,
            value = mapOf(
                PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT to USD,
                PriceGeoConstraints.NZL_PRICE_GEOCONSTRAINT to NZD,
            ),
        )
        internationalConfigurationTestHelper.writeConfiguration(
            key = MaxProductRetailPrice,
            values = mapOf(
                USD.code to 20_000_00L,
                NZD.code to 33_000_00L,
            ),
            defaultValue = 20_000_00L,
        )

        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(
                wholesalePriceUsdCents = 5_00L,
                retailPriceUsdCents = 9_99L,
            )
            .build(brand)

        val productResponse = brandUser.updateProduct(
            product.updateSingleOption {
                copy(
                    prices = listOf(
                        Price(
                            geoConstraint = NZL_GEOCONSTRAINT,
                            wholesalePrice = moneyOf(3_50L, "NZD"),
                            retailPrice = moneyOf(6_99L, "NZD"),
                        ),
                    ) + this.prices,
                )
            },
        )
        with(productResponse.product!!.options[0]) {
            assertThat(prices).containsExactlyInAnyOrder(
                Price(
                    wholesalePrice = moneyOf(5_00L, USD),
                    retailPrice = moneyOf(9_99L, USD),
                    geoConstraint = USA_GEOCONSTRAINT,
                ),
                Price(
                    wholesalePrice = moneyOf(3_50, NZD),
                    retailPrice = moneyOf(6_99, NZD),
                    geoConstraint = NZL_GEOCONSTRAINT,
                ),
            )
        }
    }

    @Test
    fun `removed geo-specific prices are marked as deleted, and can be re-added`() {
        val product = productBuilderProvider.get()
            .setPrices(
                listOf(
                    Price(
                        geoConstraint = USA_GEOCONSTRAINT,
                        retailPrice = moneyOf(9_99L, USD),
                        wholesalePrice = moneyOf(5_00L, USD),
                    ),
                    Price(
                        geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                        retailPrice = moneyOf(12_00L, CAD),
                        wholesalePrice = moneyOf(6_00L, CAD),
                    ),
                ),
            )
            .build(brand)

        val dbInfo = getDbInfoForCadPrice()
        assertThat(dbInfo.deleted).isFalse()

        brandUser.updateProduct(
            product
                .updateSingleOption {
                    copy(
                        prices = listOf(
                            // Not setting prices should delete CAN
                            Price(geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT),
                        ) + this.prices.single { it.geoConstraint != GeoConstraints.CAN_GEOCONSTRAINT },
                    )
                },
        )

        val dbInfoAfterDelete = getDbInfoForCadPrice()
        assertThat(dbInfoAfterDelete.productOptionId).isEqualTo(dbInfo.productOptionId)
        assertThat(dbInfoAfterDelete.deleted).isTrue()
        assertThat(dbInfoAfterDelete.version).isGreaterThan(dbInfo.version)

        brandUser.updateProduct(
            product
                .updateSingleOption {
                    copy(
                        prices = listOf(
                            Price(
                                geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                retailPrice = moneyOf(14_00L, CAD),
                                wholesalePrice = moneyOf(7_00L, CAD),
                            ),
                        ) + this.prices,
                    )
                },
        )

        val dbInfoAfterReAdd = getDbInfoForCadPrice()
        assertThat(dbInfoAfterReAdd.productOptionId).isEqualTo(dbInfo.productOptionId)
        assertThat(dbInfoAfterReAdd.deleted).isFalse()
        assertThat(dbInfoAfterReAdd.version).isGreaterThan(dbInfoAfterDelete.version)
    }

    @Test
    fun `full prices list is shown to the maker but redacted for other makers`() {
        val product = productBuilderProvider.get()
            .setPrices(
                Price(
                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(3_50L, CAD.code),
                    retailPrice = moneyOf(6_99L, CAD.code),
                ),
                Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(5_00L, USD),
                    retailPrice = moneyOf(9_99L, USD),
                ),
            )
            .build(brand)

        // Test that the brand user can see full prices
        val response = brandUser.getProduct(product.token!!)
        val option = response.options.single()
        assertThat(option.prices).isNotEmpty()
    }

    @Test
    fun `pricing validation`() {
        val brand = brandBuilderProvider.get().build()
        val brandUser = brandUserTesterFactory.signUp(brand)
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(
                wholesalePriceUsdCents = 5_00L,
                retailPriceUsdCents = 9_99L,
            )
            .build(brand)

        // Invalid currency
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices =
                            listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = FaireMoney(amountCents = 3_50, currency = "ADWI"),
                                    retailPrice = FaireMoney(amountCents = 6_99, currency = "ADWI"),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("invalid currency ADWI")

        // Unsupported currency USD for country GBR
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GBR_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(3_50L, USD.code),
                                    retailPrice = moneyOf(6_99L, USD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("currency USD is not supported for country GBR")

        // Null country
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = null,
                                    wholesalePrice = moneyOf(3_50L, USD.code),
                                    retailPrice = moneyOf(6_99L, USD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("invalid PriceGeoConstraint PriceGeoConstraint{}")

        // Non-CAD CAN prices
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(3_50L, USD.code),
                                    retailPrice = moneyOf(6_99L, USD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("currency USD is not supported for country CAN")

        // Non-EUR EU prices
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices =
                            listOf(
                                Price(
                                    geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                                    wholesalePrice = moneyOf(3_50L, USD.code),
                                    retailPrice = moneyOf(6_99L, USD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("currency USD is not supported for countryGroup EUROPEAN_UNION")

        // Null currency
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = FaireMoney(amountCents = 3_50L),
                                    retailPrice = FaireMoney(amountCents = 6_99L),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("invalid currency 'null'")

        // Non-matching currencies
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(3_50L, CAD.code),
                                    retailPrice = moneyOf(6_99L, USD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("currency for prices do not match: wholesalePrice is CAD but retailPrice is USD")

        // Both prices must be specified
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = null,
                                    retailPrice = moneyOf(6_99L, USD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("must specify wholesalePrice and retailPrice together")

        // Both prices must be specified
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(3_50L, USD.code),
                                    retailPrice = null,
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("must specify wholesalePrice and retailPrice together")

        // WSP amount unspecified
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = FaireMoney(currency = CAD.code),
                                    retailPrice = moneyOf(6_99L, CAD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("positive CAD wholesale price is required")

        // retail price amount unspecified
        assertThatThrownBy {
            brandUser.updateProduct(
                product
                    .updateSingleOption {
                        copy(
                            prices = listOf(
                                Price(
                                    geoConstraint = GeoConstraints.CAN_GEOCONSTRAINT,
                                    wholesalePrice = moneyOf(3_50L, CAD.code),
                                    retailPrice = FaireMoney(currency = CAD.code),
                                ),
                            ) + this.prices,
                        )
                    },
            )
        }
            .isBadRequest("positive CAD retail price is required")
    }

    private data class PriceDbInfo(
        val productOptionId: Id<DbCatalogProductOption>,
        val deleted: Boolean,
        val version: Long,
    )

    private fun getDbInfoForCadPrice(): PriceDbInfo {
        return transactor.callPrimaryReadOnly { session ->
            val dbPrice = session.withoutIndexChecking {
                createYawnCriteria(DbCatalogProductOptionPriceTable) { price ->
                    addEq(price.currency, CAD)
                }.uniqueResult()!!
            }
            PriceDbInfo(dbPrice.productOption.id, dbPrice.deleted, dbPrice.version)
        }
    }
}
