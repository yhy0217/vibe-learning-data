package com.faire.catalogs.products

import com.faire.api.hasLocalizedMessageContaining
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.service.RealBrandProductPriceValidator
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.testInfo
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.webserver.EndpointExceptionWrapper
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

private val logger = Logger.getLogger(ProductArea.PRODUCTS)

private val LIFECYCLE_STATES_WITH_VALIDATION_ERRORS = listOf(
    PUBLISHED,
    DRAFT,
    UNPUBLISHED,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS)
internal class CatalogsCustomBrandProductPriceValidatorTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandProductPriceValidator: RealBrandProductPriceValidator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @ParameterizedTest
    @MethodSource("parameters")
    fun `test product option prices validation`(
        price: ProductOption.Price,
        lifecycleState: Product.LifecycleState,
        expectedErrorMessage: String?,
    ) {
        val badPricingOption = BrandProductOptionUpdate(
            lifecycleState = lifecycleState,
            prices = listOf(price),
        )

        logger.testInfo("testing: $lifecycleState and $price)")
        logger.testInfo("expecting expectedErrorMessage: $expectedErrorMessage")

        when (lifecycleState) {
            SOFT_DELETED -> assertThatCode {
                brandProductPriceValidator.validateCustomProductOptionPrice(badPricingOption, FieldMaskTree.allFields())
            }.doesNotThrowAnyException()

            in LIFECYCLE_STATES_WITH_VALIDATION_ERRORS -> assertThatThrownBy {
                brandProductPriceValidator.validateCustomProductOptionPrice(badPricingOption, FieldMaskTree.allFields())
            }.satisfies { assertValidationException(it, expectedErrorMessage!!) }

            else -> Assertions.fail("Lifecycle state $lifecycleState is not a valid state to test for product option price validator")
        }
    }

    private fun assertValidationException(e: Throwable, expectedErrorMessage: String) {
        when (e) {
            is ProductValidationException -> {
                val localizedMessage = e.localizedMessage!!
                val translatedMessage =
                    stringTranslator.get(localizedMessage.localizationKey, *localizedMessage.formatArgs)
                assertThat(translatedMessage).isEqualTo(expectedErrorMessage)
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
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.USD),
                        retailPrice = FaireMoney(200_00L, currency = "USD"),
                        geoConstraint = null,
                    ),
                    "invalid PriceGeoConstraint PriceGeoConstraint{}",
                ),
                *generateParametersForAllLifecycleStates(
                    priceOf(
                        wholesalePrice = moneyOf(100_00L, CurrencyUnit.EUR),
                        retailPrice = moneyOf(150_00L, CurrencyUnit.EUR),
                        geoConstraint = GeoConstraint(country = ISO3166Alpha3.DEU),
                    ),
                    "cannot set geo-specific prices for country DEU",
                ),
            )
        }

        private fun generateParametersForAllLifecycleStates(
            price: ProductOption.Price,
            expectedErrorMessage: String,
        ): Array<Array<Any?>> {
            return listOf(
                PUBLISHED,
                DRAFT,
                UNPUBLISHED,
                SOFT_DELETED,
            ).map<Product.LifecycleState, Array<Any?>> { lifecycleState ->
                arrayOf(
                    price,
                    lifecycleState,
                    if (lifecycleState != SOFT_DELETED) expectedErrorMessage else null,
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
