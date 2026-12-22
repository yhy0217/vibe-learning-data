package com.faire.catalogs.products

import com.faire.address.GeoConstraints
import com.faire.api.hasLocalizedMessageContaining
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.product.ProductBuilder
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.ProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsBrandProductsApiGlobalTradeItemNumberTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `can create and update product with valid GTIN`() {
        val optionWithValidGTIN = ProductOption(
            gtin = "12345670",
            idempotenceToken = "foo",
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                ),
            ),
        )
        val validProductCreate = productBuilderProvider.get()
            .addProductOptions(optionWithValidGTIN)
            .getDraftProduct(brand.token.id)

        val createdProduct = brandUser.createProduct(validProductCreate).product!!
        assertThat(createdProduct.options.single().gtin).isEqualTo("12345670")

        val optionWithUpdatedGTIN = createdProduct.options.single().copy(gtin = "123456789012")
        val validProductUpdate = createdProduct.copy(options = listOf(optionWithUpdatedGTIN))

        val updatedProduct = brandUser.updateProduct(validProductUpdate).product!!
        assertThat(updatedProduct.options.single().gtin).isEqualTo("123456789012")

        val optionWithEmptyGTIN = createdProduct.options.single().copy(gtin = "")
        val productUpdateWithEmptyGTIN =
            createdProduct.copy(options = listOf(optionWithEmptyGTIN)).toBrandProductUpdate()

        val productWithNoGTIN = brandUser.updateProduct(productUpdateWithEmptyGTIN).product!!
        assertThat(productWithNoGTIN.options.single().gtin).isNull()
    }

    @Test
    fun `cannot create or update product with invalid GTIN`() {
        val optionWithInvalidLengthGTIN = ProductOption(
            gtin = "123456789",
            idempotenceToken = "foo",
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                ),
            ),
        )
        val invalidProductCreate = productBuilderProvider.get()
            .addProductOptions(optionWithInvalidLengthGTIN)
            .getDraftProduct(brand.token.id)

        assertThatThrownBy {
            brandUser.createProduct(invalidProductCreate)
        }.isServiceException(ProductValidationException.Type.GTIN_INCORRECT_LENGTH)
            .hasLocalizedMessageContaining(
                "A Global Trade Item Number (GTIN) appears to be invalid. GTIN codes are 8, 12, 13, or 14 digit numbers.",
            )

        val optionWithValidGTIN = optionWithInvalidLengthGTIN.copy(gtin = "12345670")
        val validProductCreate = invalidProductCreate.copy(options = listOf(optionWithValidGTIN))

        val createdProduct = brandUser.createProduct(validProductCreate).product!!
        val optionWithNonNumericGTIN = optionWithInvalidLengthGTIN.copy(gtin = "1234567A")

        val invalidProductUpdate1 = createdProduct.copy(options = listOf(optionWithNonNumericGTIN))
        assertThatThrownBy {
            brandUser.updateProduct(invalidProductUpdate1)
        }.isServiceException(ProductValidationException.Type.GTIN_NON_NUMERIC)
            .hasLocalizedMessageContaining(
                "A Global Trade Item Number (GTIN) appears to include letters or special characters. " +
                    "GTIN codes can only contain numbers.",
            )

        val optionWithInvalidGTINCheckDigit = optionWithInvalidLengthGTIN.copy(gtin = "12345671")

        val invalidProductUpdate2 = createdProduct.copy(options = listOf(optionWithInvalidGTINCheckDigit))
        assertThatThrownBy {
            brandUser.updateProduct(invalidProductUpdate2)
        }.isServiceException(ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT)
            .hasLocalizedMessageContaining(
                "A Global Trade Item Number (GTIN) appears to be invalid. " +
                    "GTIN codes are made up of Company Prefix, Item Reference, and a calculated Check Digit.",
            )
    }
}
