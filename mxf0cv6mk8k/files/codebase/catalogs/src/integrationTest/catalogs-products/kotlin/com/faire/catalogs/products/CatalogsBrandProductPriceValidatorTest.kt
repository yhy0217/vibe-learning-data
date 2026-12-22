package com.faire.catalogs.products

import com.faire.address.GeoConstraints
import com.faire.api.hasLocalizedMessageContaining
import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.RealBrandProductPriceValidator
import com.faire.catalogs.products.service.ValidatePriceContents
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.TestCoreWireCacheModule
import com.faire.core.internationalization.InternationalConfigurationTestHelper
import com.faire.core.internationalization.MaxProductRetailPrice
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.money.FakeConversionRateRetrieverServiceApi
import com.faire.product.ProductPriceSettings
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.settings.SettingsMutator
import com.faire.webserver.EndpointExceptionWrapper
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.fail
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private val LIFECYCLE_STATES_WITH_VALIDATION_ERRORS = listOf(
    Product.LifecycleState.PUBLISHED,
    Product.LifecycleState.DRAFT,
    Product.LifecycleState.UNPUBLISHED,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandProductPriceValidatorTest {

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var internationalConfigurationTestHelper: InternationalConfigurationTestHelper

    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        TestCoreWireCacheModule,
    )

    private val brandToken = Token.generate<BRAND>()

    @Inject
    private lateinit var conversionRateRetrieverServiceApi: FakeConversionRateRetrieverServiceApi

    @Inject
    private lateinit var brandProductPriceValidator: RealBrandProductPriceValidator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider

    @BeforeEach
    fun setUp() {
        internationalConfigurationTestHelper.writeConfiguration(
            key = MaxProductRetailPrice,
            values = mapOf(
                CurrencyUnit.USD.code to 500_00L,
                CurrencyUnit.GBP.code to 750_00L,
                CurrencyUnit.EUR.code to 625_00L,
            ),
            defaultValue = 500_00L,
        )
        settingsMutator.writeSingleValue(
            ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO,
            1.25,
        )
        settingsMutator.writeSingleValue(
            ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO,
            10.0,
        )

        conversionRateRetrieverServiceApi.configureRate(CurrencyUnit.USD, CurrencyUnit.GBP, 1.50)
        conversionRateRetrieverServiceApi.configureRate(CurrencyUnit.USD, CurrencyUnit.EUR, 1.25)
    }

    @ParameterizedTest
    @MethodSource("parameters")
    fun `test product option prices validation`(
        price: ProductOption.Price,
        lifecycleState: Product.LifecycleState,
        expectedErrorMessage: String?,
    ) {
        val defaultUSDPrice = priceOf(
            moneyOf(1_00L, CurrencyUnit.USD),
            moneyOf(2_00L, CurrencyUnit.USD),
            GeoConstraints.USA_GEOCONSTRAINT,
        )
        val prices = listOfNotNull(
            defaultUSDPrice.takeUnless { price.geoConstraint == GeoConstraints.USA_GEOCONSTRAINT },
            price,
        )

        val badPricingOption = BrandProductOptionUpdate(
            lifecycleState = lifecycleState,
            prices = prices,
        )

        when (lifecycleState) {
            Product.LifecycleState.SOFT_DELETED -> assertThat(
                brandProductPriceValidator.validateProductOptionPrices(
                    productOption = badPricingOption,
                    validatePriceContents = ValidatePriceContents.Yes(brandToken),
                    updateMask = FieldMaskTree.allFields(),
                ),
            ).isEmpty()
            in LIFECYCLE_STATES_WITH_VALIDATION_ERRORS -> assertThatThrownBy {
                brandProductPriceValidator.validateProductOptionPrices(
                    productOption = badPricingOption,
                    validatePriceContents = ValidatePriceContents.Yes(brandToken),
                    updateMask = FieldMaskTree.allFields(),
                )
            }.satisfies { assertValidationException(it, expectedErrorMessage!!) }
            else -> fail("Lifecycle state $lifecycleState is not a valid state to test for product option price validator")
        }
    }

    @Test
    fun `retail price errors are formatted in the brand's catalog locale, not the caller's`() {
        val frenchBrand = brandBuilderProvider.get().build(catalogLocaleKey = LocaleKey.FRENCH)

        val overMaxEuroPrice = ProductOption.Price(
            wholesalePrice = moneyOf(300_00L, CurrencyUnit.EUR),
            retailPrice = moneyOf(626_00L, CurrencyUnit.EUR),
            geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
        )

        val brandLocaleFormattedMax = MoneyFormatter.formatWithLocale(
            currencyLocaleKey = CurrencyLocaleKey.getCurrencyLocaleKeyFor(
                brandCatalogLocaleKeyProvider.getDefaultLocaleKey(frenchBrand.token),
            ),
            money = moneyOf(625_00L, CurrencyUnit.EUR),
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )
        // Guard: the brand's locale must render EUR differently than the US-English fallback the caller's session
        // would otherwise produce, otherwise this test could pass without the brand locale actually being used.
        assertThat(brandLocaleFormattedMax).isNotEqualTo(
            MoneyFormatter.formatWithLocale(
                currencyLocaleKey = CurrencyLocaleKey.USA_ENGLISH,
                money = moneyOf(625_00L, CurrencyUnit.EUR),
                showCents = MoneyFormatter.ShowCents.NONZERO,
            ),
        )

        assertThatThrownBy {
            brandProductPriceValidator.validateProductOptionPrices(
                productOption = BrandProductOptionUpdate(
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    prices = listOf(overMaxEuroPrice),
                ),
                validatePriceContents = ValidatePriceContents.Yes(frenchBrand.token),
                updateMask = FieldMaskTree.allFields(),
            )
        }.isInstanceOfSatisfying(ProductValidationException::class.java) { e ->
            val message = stringTranslator.get(e.localizedMessage!!.localizationKey, *e.localizedMessage!!.formatArgs)
            assertThat(message).contains(brandLocaleFormattedMax)
        }
    }

    private fun assertValidationException(e: Throwable, expectedErrorMessage: String) {
        when (e) {
            is ProductValidationException -> {
                val localizedMessage = e.localizedMessage!!
                val translatedMessage =
                    stringTranslator.get(localizedMessage.localizationKey, *localizedMessage.formatArgs)
                assertThat(translatedMessage).isEqualTo(expectedErrorMessage)
                assertThat(e.debugMessage).isEqualTo(expectedErrorMessage)
            }
            is EndpointExceptionWrapper -> {
                assertThat(e).hasLocalizedMessageContaining(expectedErrorMessage)
            }
            else -> assertThat(e.message).isEqualTo(expectedErrorMessage)
        }
    }

    companion object {
        @JvmStatic
        fun parameters(): Collection<Array<Any?>> {
            return listOf(
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.EUR),
                        retailPrice = null,
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    ),
                    "must specify wholesalePrice and retailPrice together",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = null,
                        retailPrice = moneyOf(100_00L, CurrencyUnit.EUR),
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    ),
                    "must specify wholesalePrice and retailPrice together",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.EUR),
                        retailPrice = moneyOf(200_00L, CurrencyUnit.CAD),
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    ),
                    "currency for prices do not match: wholesalePrice is EUR but retailPrice is CAD",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = FaireMoney(amountCents = 100_00L, currency = "badCurrency"),
                        retailPrice = FaireMoney(amountCents = 200_00L, currency = "badCurrency"),
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    ),
                    "invalid currency badCurrency",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = FaireMoney(currency = "USD"),
                        retailPrice = moneyOf(100_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    ),
                    "positive USD wholesale price is required",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.USD),
                        retailPrice = FaireMoney(currency = "USD"),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    ),
                    "positive USD retail price is required",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(-100_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(100_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    ),
                    "USD wholesale price must be greater than zero.",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(-100_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    ),
                    "USD retail price must be greater than zero.",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.EUR),
                        retailPrice = moneyOf(200_00L, CurrencyUnit.EUR),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.ITA),
                    ),
                    "cannot set geo-specific prices for country ITA",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(200_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.GBR),
                    ),
                    "currency USD is not supported for country GBR",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(200_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    ),
                    "currency USD is not supported for countryGroup EUROPEAN_UNION",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(300_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(600_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    ),
                    "Please add a retail price less than $500.",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(300_00L, CurrencyUnit.EUR),
                        retailPrice = moneyOf(626_00L, CurrencyUnit.EUR),
                        geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
                    ),
                    "Please add a retail price less than €625.",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(300_00L, CurrencyUnit.GBP),
                        retailPrice = moneyOf(751_00L, CurrencyUnit.GBP),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.GBR),
                    ),
                    "Please add a retail price less than £750.",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(105_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                    ),
                    "Retail price $105 needs to be between 1.25 and 10 times the wholesale price $100",
                ),
            )
        }

        private fun generateParametersForAllLifecycleStates(
            price: ProductOption.Price,
            expectedErrorMessage: String,
        ): Array<Array<Any?>> {
            return listOf(
                Product.LifecycleState.PUBLISHED,
                Product.LifecycleState.DRAFT,
                Product.LifecycleState.UNPUBLISHED,
                Product.LifecycleState.SOFT_DELETED,
            ).map<Product.LifecycleState, Array<Any?>> { lifecycleState ->
                arrayOf(
                    price,
                    lifecycleState,
                    if (lifecycleState != Product.LifecycleState.SOFT_DELETED) expectedErrorMessage else null,
                )
            }.toTypedArray()
        }

        private fun priceOf(
            wholesalePrice: FaireMoney?,
            retailPrice: FaireMoney?,
            geoConstraint: GeoConstraint? = null,
        ): ProductOption.Price {
            return ProductOption.Price(
                wholesalePrice = wholesalePrice,
                retailPrice = retailPrice,
                geoConstraint = geoConstraint,
            )
        }
    }
}
