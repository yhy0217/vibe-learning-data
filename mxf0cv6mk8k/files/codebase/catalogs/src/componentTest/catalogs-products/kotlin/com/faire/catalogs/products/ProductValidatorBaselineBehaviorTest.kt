package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_INCORRECT_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.GTIN_NON_NUMERIC
import com.faire.product.exceptions.ProductValidationException.Type.NAME_IS_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.RETAIL_PRICE_IS_NON_POSITIVE
import com.faire.proto.data.Product.CreatedBy.BRAND
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductOption
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import com.google.protobuf.faire.FieldMask
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VALID_GTIN = "012345678905"
private const val INVALID_GTIN = "123"
private const val INVALID_GTIN_NON_NUMERIC = "1234567890AB"
private const val VALID_WHOLESALE_PRICE_MINOR = 15_00L
private const val VALID_RETAIL_PRICE_MINOR = 30_00L
private const val NON_POSITIVE_RETAIL_PRICE_MINOR = -1_00L
private const val OVER_MAX_INFO_LENGTH = 5_001

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductValidatorBaselineBehaviorTest {
    @MiskTestModule
    private val module = ProductManagerTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productValidator: ProductValidator

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        productToken = Token.generate()
        optionToken = Token.generate()
    }

    @Test
    fun `validateInputProductForUpdate on draft ignores invalid product-level fields when options are valid`() {
        val validPrice = buildUsaPrice(
            wholesalePriceMinor = VALID_WHOLESALE_PRICE_MINOR,
            retailPriceMinor = VALID_RETAIL_PRICE_MINOR,
        )
        val result = productValidator.validateInputProductForUpdate(
            product = BrandProductUpdate(
                token = productToken.id,
                brandToken = brand.token.id,
                name = "",
                lifecycleState = DRAFT,
                updateMask = FieldMask(paths = listOf("name", "options")),
                options = listOf(
                    BrandProductOptionUpdate(
                        token = optionToken.id,
                        gtin = VALID_GTIN,
                        prices = listOf(validPrice),
                        updateMask = FieldMask(paths = listOf("gtin", "prices")),
                    ),
                ),
            ),
            productCreationSource = null,
        )

        val validatedOption = result.data.validatedOptions.single()
        with(validatedOption) {
            assertThat(globalTradeItemNumber).isEqualTo(GlobalTradeItemNumber.createOrThrow(VALID_GTIN))
            assertThat(prices.values.single()).isInstanceOf(ValidatedOptionPrice.Update::class.java)
            assertThat(updateMask.contains(BrandProductOptionUpdate::gtin)).isTrue()
            assertThat(updateMask.contains(BrandProductOptionUpdate::prices)).isTrue()
            assertThat(updateMask.contains(BrandProductOptionUpdate::lifecycleState)).isFalse()
        }
    }

    @Test
    fun `validateInputProductForUpdate on draft rejects invalid option GTIN`() {
        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = BrandProductUpdate(
                    token = productToken.id,
                    brandToken = brand.token.id,
                    lifecycleState = DRAFT,
                    options = listOf(
                        BrandProductOptionUpdate(
                            token = optionToken.id,
                            gtin = INVALID_GTIN,
                            updateMask = FieldMask(paths = listOf("gtin")),
                        ),
                    ),
                ),
                productCreationSource = null,
            )
        }.isServiceException(GTIN_INCORRECT_LENGTH)
    }

    @Test
    fun `validateInputProductForUpdate on draft rejects invalid option price`() {
        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = BrandProductUpdate(
                    token = productToken.id,
                    brandToken = brand.token.id,
                    lifecycleState = DRAFT,
                    options = listOf(
                        BrandProductOptionUpdate(
                            token = optionToken.id,
                            prices = listOf(
                                buildUsaPrice(
                                    wholesalePriceMinor = VALID_WHOLESALE_PRICE_MINOR,
                                    retailPriceMinor = NON_POSITIVE_RETAIL_PRICE_MINOR,
                                ),
                            ),
                            updateMask = FieldMask(paths = listOf("prices")),
                        ),
                    ),
                ),
                productCreationSource = null,
            )
        }.isServiceException(RETAIL_PRICE_IS_NON_POSITIVE)
    }

    @Test
    fun `validateInputProductForUpdate rejects invalid brandless partial option patch even when options omitted from product updateMask`() {
        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = BrandProductUpdate(
                    token = productToken.id,
                    updateMask = FieldMask(paths = listOf("name")),
                    options = listOf(
                        BrandProductOptionUpdate(
                            token = optionToken.id,
                            prices = listOf(
                                buildUsaPrice(
                                    wholesalePriceMinor = VALID_WHOLESALE_PRICE_MINOR,
                                    retailPriceMinor = NON_POSITIVE_RETAIL_PRICE_MINOR,
                                ),
                            ),
                            updateMask = FieldMask(paths = listOf("prices")),
                        ),
                    ),
                ),
                productCreationSource = null,
            )
        }.isServiceException(RETAIL_PRICE_IS_NON_POSITIVE)
    }

    @Test
    fun `validateInputProductForUpdate returns parsed GTIN, prices, and mask on valid brandless partial option patch`() {
        val validPrice = buildUsaPrice(
            wholesalePriceMinor = VALID_WHOLESALE_PRICE_MINOR,
            retailPriceMinor = VALID_RETAIL_PRICE_MINOR,
        )

        val result = productValidator.validateInputProductForUpdate(
            product = BrandProductUpdate(
                token = productToken.id,
                updateMask = FieldMask(paths = listOf("name")),
                options = listOf(
                    BrandProductOptionUpdate(
                        token = optionToken.id,
                        gtin = VALID_GTIN,
                        prices = listOf(validPrice),
                        updateMask = FieldMask(paths = listOf("prices", "gtin")),
                    ),
                ),
            ),
            productCreationSource = null,
        )

        val validatedOption = result.data.validatedOptions.single()
        val updatedPrice = validatedOption.prices.values.single() as ValidatedOptionPrice.Update
        with(validatedOption) {
            assertThat(globalTradeItemNumber).isEqualTo(GlobalTradeItemNumber.createOrThrow(VALID_GTIN))
            assertThat(updateMask.contains(BrandProductOptionUpdate::prices)).isTrue()
            assertThat(updateMask.contains(BrandProductOptionUpdate::gtin)).isTrue()
            assertThat(updateMask.contains(BrandProductOptionUpdate::lifecycleState)).isFalse()
        }
        with(updatedPrice) {
            assertThat(wholesalePriceMinor).isEqualTo(VALID_WHOLESALE_PRICE_MINOR.toULong())
            assertThat(retailPriceMinor).isEqualTo(VALID_RETAIL_PRICE_MINOR.toULong())
        }
    }

    @Test
    fun `validateInputProductForUpdate preserves last-entry-wins option mask per token on non-published updates`() {
        val duplicateOptionToken = Token.generate<PRODUCT_OPTION>()
        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = BrandProductUpdate(
                    token = productToken.id,
                    lifecycleState = DRAFT,
                    options = listOf(
                        BrandProductOptionUpdate(
                            token = duplicateOptionToken.id,
                            gtin = INVALID_GTIN,
                            updateMask = FieldMask(paths = listOf("name")),
                        ),
                        BrandProductOptionUpdate(
                            token = duplicateOptionToken.id,
                            gtin = null,
                            updateMask = FieldMask(paths = listOf("gtin")),
                        ),
                    ),
                ),
                productCreationSource = null,
            )
        }.isServiceException(GTIN_INCORRECT_LENGTH)
    }

    @Test
    fun `validateInputProductForUpdate on published rejects missing product-level name`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)

        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = BrandProductUpdate(
                    token = product.token,
                    brandToken = brand.token.id,
                    name = "",
                    lifecycleState = PUBLISHED,
                    updateMask = FieldMask(paths = listOf("name")),
                ),
                productCreationSource = null,
            )
        }.isServiceException(NAME_IS_MISSING)
    }

    @Test
    fun `validateInputProductForUpdate on published rejects invalid option GTIN`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)

        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = BrandProductUpdate(
                    token = product.token,
                    brandToken = brand.token.id,
                    lifecycleState = PUBLISHED,
                    updateMask = FieldMask(paths = listOf("options")),
                    options = listOf(
                        BrandProductOptionUpdate(
                            token = product.options.first().token,
                            gtin = INVALID_GTIN,
                            updateMask = FieldMask(paths = listOf("gtin")),
                        ),
                    ),
                ),
                productCreationSource = null,
            )
        }.isServiceException(GTIN_INCORRECT_LENGTH)
    }

    @Test
    fun `validateInputProductForCreate enforces product-level validators even for draft products`() {
        val persistedProduct = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .build(brand)
        val createRequest = persistedProduct.toBrandProductUpdate().copy(
            token = null,
            name = "",
            lifecycleState = DRAFT,
        )

        assertThatThrownBy {
            productValidator.validateInputProductForCreate(
                product = createRequest,
                productCreationSource = ProductCreationSource(
                    createdBy = BRAND,
                    createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
                    createdByUserToken = null,
                ),
            )
        }.isServiceException(NAME_IS_MISSING)
    }

    @Test
    fun `validateProductPostUpdate enforces product-level validators even for draft products`() {
        val persistedProduct = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .build(brand)
        val postUpdateProduct = persistedProduct.toBrandProductUpdate().copy(
            name = "",
            lifecycleState = DRAFT,
        )

        assertThatThrownBy {
            productValidator.validateProductPostUpdate(
                product = postUpdateProduct,
                productCreationSource = null,
            )
        }.isServiceException(NAME_IS_MISSING)
    }

    @Test
    fun `pre-create collects product, bad-request, and nested option failures while preserving first error`() {
        val baseProduct = buildPublishedUpdate()
        val invalidPrice = buildUsaPrice(
            wholesalePriceMinor = VALID_WHOLESALE_PRICE_MINOR,
            retailPriceMinor = NON_POSITIVE_RETAIL_PRICE_MINOR,
        )
        val invalidProduct = baseProduct.copy(
            token = null,
            name = "",
            productInformation = overLengthProductInformation(),
            options = listOf(
                baseProduct.options.first().copy(
                    token = null,
                    gtin = INVALID_GTIN,
                    prices = listOf(invalidPrice),
                    updateMask = FieldMask(paths = listOf("gtin", "prices")),
                ),
            ),
            updateMask = FieldMask(paths = listOf("name", "productInformation", "options")),
        )

        val outcome = productValidator.validateInputProductForCreateWithResult(
            product = invalidProduct,
            productCreationSource = creationSource(),
        )

        with(outcome.validationResult) {
            assertThat(validationErrors.map { it.type }).containsExactly(
                NAME_IS_MISSING,
                GTIN_INCORRECT_LENGTH,
                RETAIL_PRICE_IS_NON_POSITIVE,
            )
            assertThat(badRequestExceptions).hasSize(1)
        }

        assertThatThrownBy {
            productValidator.validateInputProductForCreate(
                product = invalidProduct,
                productCreationSource = creationSource(),
            )
        }
            .isServiceException(NAME_IS_MISSING)
            .satisfies({ thrown ->
                assertSuppressedErrors(
                    thrown,
                    ExpectedBadRequest,
                    ExpectedValidation(GTIN_INCORRECT_LENGTH),
                    ExpectedValidation(RETAIL_PRICE_IS_NON_POSITIVE),
                )
            })
    }

    @Test
    fun `published pre-update collects product, bad-request, and nested option failures while preserving first error`() {
        val baseProduct = buildPublishedUpdate()
        val invalidProduct = baseProduct.copy(
            name = "",
            productInformation = overLengthProductInformation(),
            options = listOf(
                baseProduct.options.first().copy(
                    gtin = INVALID_GTIN,
                    prices = listOf(missingRetailPrice()),
                    updateMask = FieldMask(paths = listOf("gtin", "lifecycleState", "prices")),
                ),
            ),
            updateMask = FieldMask(paths = listOf("name", "productInformation", "options")),
        )

        val outcome = productValidator.validateInputProductForUpdateWithResult(
            product = invalidProduct,
            productCreationSource = creationSource(),
        )

        with(outcome.validationResult) {
            assertThat(validationErrors.map { it.type }).containsExactly(
                NAME_IS_MISSING,
                GTIN_INCORRECT_LENGTH,
            )
            assertThat(badRequestExceptions).hasSize(2)
        }

        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = invalidProduct,
                productCreationSource = creationSource(),
            )
        }
            .isServiceException(NAME_IS_MISSING)
            .satisfies({ thrown ->
                assertSuppressedErrors(
                    thrown,
                    ExpectedBadRequest,
                    ExpectedValidation(GTIN_INCORRECT_LENGTH),
                    ExpectedBadRequest,
                )
            })
    }

    @Test
    fun `non-published pre-update collects inline price and GTIN errors across options preserving price before GTIN`() {
        val secondOptionToken = Token.generate<PRODUCT_OPTION>()
        val nonPositivePrice = buildUsaPrice(
            wholesalePriceMinor = VALID_WHOLESALE_PRICE_MINOR,
            retailPriceMinor = NON_POSITIVE_RETAIL_PRICE_MINOR,
        )
        val draftProduct = BrandProductUpdate(
            token = productToken.id,
            brandToken = brand.token.id,
            name = "",
            lifecycleState = DRAFT,
            updateMask = FieldMask(paths = listOf("name", "options")),
            options = listOf(
                BrandProductOptionUpdate(
                    token = optionToken.id,
                    prices = listOf(nonPositivePrice),
                    gtin = INVALID_GTIN,
                    updateMask = FieldMask(paths = listOf("prices", "gtin")),
                ),
                BrandProductOptionUpdate(
                    token = secondOptionToken.id,
                    prices = listOf(missingRetailPrice()),
                    gtin = INVALID_GTIN_NON_NUMERIC,
                    updateMask = FieldMask(paths = listOf("prices", "gtin")),
                ),
            ),
        )

        val outcome = productValidator.validateInputProductForUpdateWithResult(
            product = draftProduct,
            productCreationSource = null,
        )

        with(outcome.validationResult) {
            assertThat(validationErrors.map { it.type }).containsExactly(
                RETAIL_PRICE_IS_NON_POSITIVE,
                GTIN_INCORRECT_LENGTH,
                GTIN_NON_NUMERIC,
            )
            assertThat(badRequestExceptions).hasSize(1)
        }

        assertThatThrownBy {
            productValidator.validateInputProductForUpdate(
                product = draftProduct,
                productCreationSource = null,
            )
        }
            .isServiceException(RETAIL_PRICE_IS_NON_POSITIVE)
            .satisfies({ thrown ->
                assertSuppressedErrors(
                    thrown,
                    ExpectedValidation(GTIN_INCORRECT_LENGTH),
                    ExpectedBadRequest,
                    ExpectedValidation(GTIN_NON_NUMERIC),
                )
            })
    }

    @Test
    fun `post-update collects all validation failures across product and option validators`() {
        val baseProduct = buildPublishedUpdate()
        val invalidProduct = baseProduct.copy(
            name = "",
            options = listOf(
                baseProduct.options.first().copy(
                    gtin = INVALID_GTIN,
                ),
            ),
        )

        val result = productValidator.validateProductPostUpdateWithResult(
            product = invalidProduct,
            productCreationSource = creationSource(),
        )

        assertThat(result.validationErrors.map { it.type }).containsExactly(
            NAME_IS_MISSING,
            GTIN_INCORRECT_LENGTH,
        )
        assertThatThrownBy {
            productValidator.validateProductPostUpdate(
                product = invalidProduct,
                productCreationSource = creationSource(),
            )
        }
            .isServiceException(NAME_IS_MISSING)
            .satisfies({ thrown ->
                assertSuppressedErrors(thrown, ExpectedValidation(GTIN_INCORRECT_LENGTH))
            })
    }

    private fun buildPublishedUpdate(): BrandProductUpdate {
        return productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)
            .toBrandProductUpdate()
    }

    private fun creationSource(): ProductCreationSource {
        return ProductCreationSource(
            createdBy = BRAND,
            createdWith = BRAND_PORTAL_SINGLE_PRODUCT,
            createdByUserToken = null,
        )
    }

    private fun overLengthProductInformation(): List<ProductInformation> {
        return listOf(
            ProductInformation(
                fieldName = ProductInformation.FieldName.FOOD_AND_BEVERAGE_INGREDIENTS,
                fieldContent = "a".repeat(OVER_MAX_INFO_LENGTH),
            ),
        )
    }

    private fun missingRetailPrice(): ProductOption.Price {
        return buildUsaPrice(
            wholesalePriceMinor = VALID_WHOLESALE_PRICE_MINOR,
            retailPriceMinor = VALID_RETAIL_PRICE_MINOR,
        ).copy(retailPrice = null)
    }

    private fun assertSuppressedErrors(thrown: Throwable, vararg expected: ExpectedSuppressed) {
        assertThat(thrown.suppressed).hasSize(expected.size)
        thrown.suppressed.zip(expected).forEach { (actual, expectedError) ->
            when (expectedError) {
                ExpectedBadRequest -> assertThat(actual).isBadRequest()
                is ExpectedValidation -> assertThat(actual).isServiceException(expectedError.type)
            }
        }
    }
}

private sealed interface ExpectedSuppressed
private data object ExpectedBadRequest : ExpectedSuppressed
private data class ExpectedValidation(val type: ProductValidationException.Type) : ExpectedSuppressed
