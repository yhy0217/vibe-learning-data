package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.ProductOptionPriceValidatorTest.FakeBrandProductPriceValidator.Action.ValidateProductOptionPrices
import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.ProductOptionPriceValidator
import com.faire.catalogs.products.service.BrandProductPriceValidator
import com.faire.catalogs.products.service.ProductValidator
import com.faire.catalogs.products.service.ValidatePriceContents
import com.faire.catalogs.products.validation.service.ValidatedOptionPrice
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.localization.NoopStringTranslator
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// Dummy map to make sure builder value is set
private val VALIDATED_PRICES = mapOf(
    PriceGeoConstraint() to ValidatedOptionPrice.Delete(PriceGeoConstraint()),
)
private val PRODUCT_OPTION_UPDATE = BrandProductOptionUpdate(brandCode = "sku")
private val ALL_OPTION_FIELDS_MASK = FieldMaskTree.allFields<BrandProductOptionUpdate>()
private val ALL_PRODUCT_FIELDS_MASK = FieldMaskTree.allFields<BrandProductUpdate>()
private val BRAND_TOKEN = "b_123".toToken<BRAND>()

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductOptionPriceValidatorTest {
    private lateinit var validator: BrandProductOptionUpdateValidatorProxy
    private lateinit var fakeBrandProductPriceValidator: FakeBrandProductPriceValidator

    @BeforeEach
    fun setup() {
        fakeBrandProductPriceValidator = FakeBrandProductPriceValidator()
        validator = ProductOptionPriceValidator(
            brandProductPriceValidator = fakeBrandProductPriceValidator,
            stringTranslator = NoopStringTranslator(),
        ).testProxy()
    }

    @Test
    fun `validate should call validateCustomProductOptionPrice when merchandisingType is CUSTOM`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            merchandisingType = Product.MerchandisingType.CUSTOM,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val action = fakeBrandProductPriceValidator.actions.single()
        assertThat(action).isInstanceOf(FakeBrandProductPriceValidator.Action.ValidateCustomProductOption::class.java)
        with(action as FakeBrandProductPriceValidator.Action.ValidateCustomProductOption) {
            assertThat(productOption).isEqualTo(PRODUCT_OPTION_UPDATE)
            assertThat(updateMask).isEqualTo(ALL_OPTION_FIELDS_MASK)
        }
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with Yes when REGULAR and conditions met`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val action = fakeBrandProductPriceValidator.actions.single()
        assertThat(action).isInstanceOf(ValidateProductOptionPrices::class.java)
        with(action as ValidateProductOptionPrices) {
            assertThat(productOption).isEqualTo(PRODUCT_OPTION_UPDATE)
            assertThat(updateMask).isEqualTo(ALL_OPTION_FIELDS_MASK)
            assertThat(validatePriceContents).isEqualTo(ValidatePriceContents.Yes(BRAND_TOKEN))
        }
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with No when merchandisingType is REGULAR and lifecycleState is DRAFT`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.DRAFT, // Condition for No
            state = Product.State.FOR_SALE,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.No)
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with No when merchandisingType is REGULAR and state is DELETED`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.DELETED, // Condition for No
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.No)
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with No when merchandisingType is REGULAR and lifecycleState is SOFT_DELETED`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.SOFT_DELETED, // Condition for No
            state = Product.State.FOR_SALE,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.No)
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with No when merchandisingType is REGULAR and validationFor is PRE_UPDATE`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.PRE_UPDATE, // Condition for No
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.No)
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with Yes when merchandisingType is REGULAR and validationFor is PRE_CREATE`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = null,
            state = null,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.PRE_CREATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.Yes(BRAND_TOKEN))
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with No when merchandisingType is REGULAR and validationFor is PRE_CREATE for a DRAFT`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.DRAFT,
            state = null,
            merchandisingType = Product.MerchandisingType.REGULAR,
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.PRE_CREATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.No)
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with Yes when merchandisingType is UNKNOWN and conditions met`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            merchandisingType = Product.MerchandisingType.MERCHANDISING_TYPE_UNKNOWN, // Test case
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.Yes(BRAND_TOKEN))
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with Yes when merchandisingType is DISPLAY and conditions met`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            merchandisingType = Product.MerchandisingType.DISPLAY, // Test case
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.Yes(BRAND_TOKEN))
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    @Test
    fun `validate should call validateProductOptionPrices with Yes when merchandisingType is null and conditions met`() {
        val productUpdateDetails = ProductUpdateDetails(
            brandToken = BRAND_TOKEN,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            state = Product.State.FOR_SALE,
            merchandisingType = null, // Test case
            preorderable = false,
            keepActivePastOrderByDate = false,
        )
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = PRODUCT_OPTION_UPDATE,
            updateMask = ALL_OPTION_FIELDS_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = PRODUCT_OPTION_UPDATE,
            productUpdateDetails = productUpdateDetails,
            productOptionUpdateMask = ALL_OPTION_FIELDS_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
            validationFor = ProductValidator.ValidationFor.POST_UPDATE,
        )

        assertThat(errors).isEmpty()
        val pricesAction = fakeBrandProductPriceValidator.actions.single() as ValidateProductOptionPrices
        assertThat(pricesAction.validatePriceContents).isEqualTo(ValidatePriceContents.Yes(BRAND_TOKEN))
        assertThat(validatedOptionDataBuilder.build().prices).isEqualTo(VALIDATED_PRICES)
    }

    private class FakeBrandProductPriceValidator : BrandProductPriceValidator {
        val actions: MutableList<Action> = mutableListOf()

        override fun validateCustomProductOptionPrice(
            productOption: BrandProductOptionUpdate,
            updateMask: FieldMaskTree<BrandProductOptionUpdate>,
        ): Map<PriceGeoConstraint, ValidatedOptionPrice> {
            actions.add(
                Action.ValidateCustomProductOption(
                    productOption = productOption,
                    updateMask = updateMask,
                ),
            )
            return VALIDATED_PRICES
        }

        override fun validateProductOptionPrices(
            productOption: BrandProductOptionUpdate,
            validatePriceContents: ValidatePriceContents,
            updateMask: FieldMaskTree<BrandProductOptionUpdate>,
        ): Map<PriceGeoConstraint, ValidatedOptionPrice> {
            actions.add(
                ValidateProductOptionPrices(
                    productOption = productOption,
                    validatePriceContents = validatePriceContents,
                    updateMask = updateMask,
                ),
            )
            return VALIDATED_PRICES
        }

        override fun validateCustomizationCharges(customization: ProductCustomization) {
            throw UnsupportedOperationException()
        }

        override fun validatePrices(
            prices: List<ProductOption.Price>,
            validatePriceContents: ValidatePriceContents,
        ): Map<PriceGeoConstraint, ValidatedOptionPrice> {
            throw UnsupportedOperationException()
        }

        override fun validatePrice(
            price: ProductOption.Price,
            validatePriceContents: ValidatePriceContents,
        ): ValidatedOptionPrice {
            throw UnsupportedOperationException()
        }

        sealed interface Action {
            data class ValidateCustomProductOption(
                val productOption: BrandProductOptionUpdate,
                val updateMask: FieldMaskTree<BrandProductOptionUpdate>,
            ) : Action

            data class ValidateProductOptionPrices(
                val productOption: BrandProductOptionUpdate,
                val validatePriceContents: ValidatePriceContents,
                val updateMask: FieldMaskTree<BrandProductOptionUpdate>,
            ) : Action
        }
    }
}
