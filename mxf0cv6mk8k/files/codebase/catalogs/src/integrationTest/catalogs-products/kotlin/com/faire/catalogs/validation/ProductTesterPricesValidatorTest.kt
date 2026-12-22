package com.faire.catalogs.validation

import com.faire.address.Country
import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.validation.BrandProductUpdateValidatorProxy
import com.faire.catalogs.products.validation.service.ProductPriceGeoConstraintValidator
import com.faire.catalogs.products.validation.service.ProductTesterPricesValidator
import com.faire.catalogs.products.validation.testProxy
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.GeoSpecificPricing
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductTesterPrice
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.product.BrandProductUpdate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRICING)
@MiskTest(startService = false)
internal class ProductTesterPricesValidatorTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    private lateinit var validator: BrandProductUpdateValidatorProxy

    @Inject
    private lateinit var geoSpecificPricing: GeoSpecificPricing

    @BeforeEach
    fun setUp() {
        validator = ProductTesterPricesValidator(
            stringTranslator = NoopStringTranslator(),
            geoConstraintValidator = ProductPriceGeoConstraintValidator(geoSpecificPricing = geoSpecificPricing),
        ).testProxy()
    }

    @Test
    fun `empty result if testerPrices are not present in updateMask`() {
        // given
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.Companion.create(updateMask))).isEmpty()
    }

    @Test
    fun `badRequest if testerPrice is null`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = null,
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
        )

        // then
        assertBadRequest(testerPrices) { "testerPrice cannot be null" }
        assertBadRequestWithMask(testerPrices) { "testerPrice cannot be null" }
    }

    @Test
    fun `throws ProductValidationException if amountCents is null for testerPrice`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(null, "USD"),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
        )

        // then
        assertProductValidationException(
            testerPrices,
            ProductValidationException.Type.TESTER_PRICE_AMOUNT_MISSING,
            "product.validation.tester_price_amount_missing",
        )
        assertProductValidationExceptionWithMask(
            testerPrices,
            ProductValidationException.Type.TESTER_PRICE_AMOUNT_MISSING,
            "product.validation.tester_price_amount_missing",
        )
    }

    @Test
    fun `throws ProductValidationException if amountCents is negative for testerPrice`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(-100, "USD"),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
        )

        // then
        assertProductValidationException(
            testerPrices,
            ProductValidationException.Type.TESTER_PRICE_IS_NON_POSITIVE,
            "product.validation.tester_price_is_non_positive",
        )
        assertProductValidationExceptionWithMask(
            testerPrices,
            ProductValidationException.Type.TESTER_PRICE_IS_NON_POSITIVE,
            "product.validation.tester_price_is_non_positive",
        )
    }

    @Test
    fun `empty result if amountCents is zero for testerPrice`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(0, "USD"),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::testerPrices).withValue(testerPrices)
            .build()
        val productUpdate = BrandProductUpdate(testerPrices = testerPrices)

        // then - should not throw exception
        assertThat(validator.validate(productUpdate, FieldMaskTree.Companion.allFields())).isEmpty()
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.Companion.create(updateMask))).isEmpty()
    }

    @Test
    fun `badRequest if currency is null for testerPrice`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(100, null),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
        )

        // then
        assertBadRequest(testerPrices) { "testerPrice.currency cannot be null" }
        assertBadRequestWithMask(testerPrices) { "testerPrice.currency cannot be null" }
    }

    @Test
    fun `badRequest if illegal currency is used for testerPrice`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(100, "XYZ"),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
        )

        // then
        assertBadRequest(testerPrices) { "invalid currency XYZ" }
        assertBadRequestWithMask(testerPrices) { "invalid currency XYZ" }
    }

    @Test
    fun `badRequest if unsupported country is used for testerPrice`() {
        // given - Country.AGO is not supported
        val country = Country.AGO.iso3166alpha3
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(100, "USD"),
                geoConstraint = GeoConstraint(country = country),
            ),
        )

        // then
        assertBadRequest(testerPrices) { "cannot set geo-specific prices for country $country" }
        assertBadRequestWithMask(testerPrices) { "cannot set geo-specific prices for country $country" }
    }

    @Test
    fun `badRequest if unsupported countryGroup is used for testerPrice`() {
        // given - CountryGroup.ASIA is not supported
        val countryGroup = CountryGroup.ASIA
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(100, "USD"),
                geoConstraint = GeoConstraint(countryGroup = countryGroup),
            ),
        )

        // then
        assertBadRequest(testerPrices) { "cannot set geo-specific prices for countryGroup $countryGroup" }
        assertBadRequestWithMask(testerPrices) { "cannot set geo-specific prices for countryGroup $countryGroup" }
    }

    @Test
    fun `badRequest if currency is not supported for country`() {
        // given - USD is not supported for Country.CAN
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(100, "USD"),
                geoConstraint = GeoConstraint(country = Country.CAN.iso3166alpha3),
            ),
        )

        // then
        assertBadRequest(testerPrices) { "currency USD is not supported for country CAN" }
        assertBadRequestWithMask(testerPrices) { "currency USD is not supported for country CAN" }
    }

    @Test
    fun `badRequest if currency is not supported for countryGroup`() {
        // given - USD is not supported for CountryGroup.ASIA
        val countryGroup = CountryGroup.EUROPEAN_UNION
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = FaireMoney(100, "USD"),
                geoConstraint = GeoConstraint(countryGroup = countryGroup),
            ),
        )

        // then
        assertBadRequest(testerPrices) { "currency USD is not supported for countryGroup $countryGroup" }
        assertBadRequestWithMask(testerPrices) { "currency USD is not supported for countryGroup $countryGroup" }
    }

    @Test
    fun `error is returned if testerPrices have duplicate currency`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = moneyOf(100, "USD"),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
            ProductTesterPrice(
                testerPrice = moneyOf(200, "USD"),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::testerPrices).withValue(testerPrices)
            .build()
        val productUpdate = BrandProductUpdate(testerPrices = testerPrices)

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.Companion.create(updateMask)))
            .singleElement().satisfies { error ->
                assertDuplicateCurrencyError(error)
            }
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.Companion.create(updateMask)))
            .singleElement().satisfies { error ->
                assertDuplicateCurrencyError(error)
            }
    }

    @Test
    fun `empty result if testerPrices have correct geoConstraints, currency and amountCents`() {
        // given
        val testerPrices = listOf(
            ProductTesterPrice(
                testerPrice = moneyOf(100, CurrencyUnit.USD),
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
            ),
            ProductTesterPrice(
                testerPrice = moneyOf(140, CurrencyUnit.CAD),
                geoConstraint = GeoConstraint(country = Country.CAN.iso3166alpha3),
            ),
            ProductTesterPrice(
                testerPrice = moneyOf(120, CurrencyUnit.EUR),
                geoConstraint = GeoConstraint(countryGroup = CountryGroup.EUROPEAN_UNION),
            ),
            ProductTesterPrice(
                testerPrice = moneyOf(130, CurrencyUnit.GBP),
                geoConstraint = GeoConstraint(country = Country.GBR.iso3166alpha3),
            ),
            ProductTesterPrice(
                testerPrice = moneyOf(80, CurrencyUnit.AUD),
                geoConstraint = GeoConstraint(country = Country.AUS.iso3166alpha3),
            ),
        )
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::testerPrices).withValue(testerPrices)
            .build()
        val productUpdate = BrandProductUpdate(testerPrices = testerPrices)

        // then
        assertThat(validator.validate(productUpdate, FieldMaskTree.Companion.allFields())).isEmpty()
        assertThat(validator.validate(productUpdateWithMask, FieldMaskTree.Companion.create(updateMask))).isEmpty()
    }

    private fun assertDuplicateCurrencyError(error: ProductValidationException) {
        assertThat(error.type).isEqualTo(ProductValidationException.Type.DUPLICATE_CURRENCY_FOR_TESTER_PRICE)
        assertThat(error.localizedMessage!!.localizationKey)
            .isEqualTo("product.validation.duplicate_currency_for_tester_price")
        assertThat(error.localizedMessage!!.formatArgs).containsExactly("USD")
        assertThat(error.debugMessage).isEqualTo("product.validation.duplicate_currency_for_tester_price:USD")
    }

    private fun assertBadRequestWithMask(
        testerPrices: List<ProductTesterPrice>,
        errorMessageProvider: () -> String,
    ) {
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::testerPrices).withValue(testerPrices)
            .build()

        assertThatThrownBy {
            validator.validate(productUpdate, FieldMaskTree.Companion.create(updateMask))
        }.isBadRequest(errorMessageProvider())
    }

    private fun assertBadRequest(
        testerPrices: List<ProductTesterPrice>,
        errorMessageProvider: () -> String,
    ) {
        assertThatThrownBy {
            validator.validate(BrandProductUpdate(testerPrices = testerPrices), FieldMaskTree.Companion.allFields())
        }.isBadRequest(errorMessageProvider())
    }

    private fun assertProductValidationException(
        testerPrices: List<ProductTesterPrice>,
        expectedType: ProductValidationException.Type,
        expectedLocalizationKey: String,
    ) {
        assertThatThrownBy {
            validator.validate(BrandProductUpdate(testerPrices = testerPrices), FieldMaskTree.Companion.allFields())
        }.isInstanceOf(ProductValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductValidationException
                assertThat(validationException.type).isEqualTo(expectedType)
                assertThat(validationException.localizedMessage?.localizationKey).isEqualTo(expectedLocalizationKey)
            }
    }

    private fun assertProductValidationExceptionWithMask(
        testerPrices: List<ProductTesterPrice>,
        expectedType: ProductValidationException.Type,
        expectedLocalizationKey: String,
    ) {
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::testerPrices).withValue(testerPrices)
            .build()

        assertThatThrownBy {
            validator.validate(productUpdate, FieldMaskTree.Companion.create(updateMask))
        }.isInstanceOf(ProductValidationException::class.java)
            .satisfies { exception ->
                val validationException = exception as ProductValidationException
                assertThat(validationException.type).isEqualTo(expectedType)
                assertThat(validationException.localizedMessage?.localizationKey).isEqualTo(expectedLocalizationKey)
            }
    }
}
