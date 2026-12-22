package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.ProductOptionGTINValidator
import com.faire.catalogs.products.validation.service.ValidatedProductOptionData
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.GlobalTradeItemNumber
import com.faire.product.exceptions.ProductValidationException
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val DEFAULT_PRODUCT_UPDATE_DETAILS = ProductUpdateDetails(
    brandToken = "b_123".toToken(),
    preorderable = false,
    lifecycleState = Product.LifecycleState.PUBLISHED,
    merchandisingType = Product.MerchandisingType.REGULAR,
    state = null,
    keepActivePastOrderByDate = null,
)

private val ALL_PRODUCT_FIELDS_MASK = FieldMaskTree.allFields<BrandProductUpdate>()
private const val VALID_GTIN_12 = "012345678905"

private val GTIN_ONLY_PRODUCT_OPTION_MASK: FieldMaskTree<BrandProductOptionUpdate> = FieldMaskTree.create(
    MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
        .addProperty(BrandProductOptionUpdate::gtin)
        .withValue(VALID_GTIN_12)
        .build()
        .second,
)
private val EMPTY_PRODUCT_OPTION_MASK: FieldMaskTree<BrandProductOptionUpdate> = FieldMaskTree.create(
    MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
        .build()
        .second,
)

@TagProductArea(ProductArea.PRODUCTS)
internal class ProductOptionGTINValidatorTest {
    private val validator = ProductOptionGTINValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `should skip validation if gtin is not in update mask`() {
        val productOptionUpdate = BrandProductOptionUpdate(gtin = VALID_GTIN_12)
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = EMPTY_PRODUCT_OPTION_MASK,
        )
        val (_, productOptionUpdateMaskProto) = MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
            .addProperty(BrandProductOptionUpdate::brandCode).withValue("some-sku")
            .build()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMaskProto),
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
        )

        assertThat(errors).isEmpty()
        val validatedData = validatedOptionDataBuilder.build()
        assertThat(validatedData.globalTradeItemNumber).isNull()
    }

    @Test
    fun `should skip validation if gtin is null`() {
        val productOptionUpdate = BrandProductOptionUpdate(gtin = null)
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
        )

        assertThat(errors).isEmpty()
        val validatedData = validatedOptionDataBuilder.build()
        assertThat(validatedData.globalTradeItemNumber).isNull()
    }

    @Test
    fun `should skip validation if gtin is empty`() {
        val productOptionUpdate = BrandProductOptionUpdate(gtin = "")
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
        )

        assertThat(errors).isEmpty()
        val validatedData = validatedOptionDataBuilder.build()
        assertThat(validatedData.globalTradeItemNumber).isNull()
    }

    @Test
    fun `should validate successfully and set gtin if gtin is valid`() {
        val productOptionUpdate = BrandProductOptionUpdate(gtin = VALID_GTIN_12)
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
        )

        assertThat(errors).isEmpty()
        val validatedData = validatedOptionDataBuilder.build()
        assertThat(validatedData.globalTradeItemNumber).isEqualTo(GlobalTradeItemNumber.createOrThrow(VALID_GTIN_12))
    }

    @Test
    fun `should throw GTIN_INCORRECT_LENGTH if gtin has incorrect length`() {
        val incorrectLengthGtin = "12345"
        val productOptionUpdate = BrandProductOptionUpdate(gtin = incorrectLengthGtin)
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
        )

        assertThat(errors).singleElement().satisfies { error ->
            with(error) {
                assertThat(type).isEqualTo(ProductValidationException.Type.GTIN_INCORRECT_LENGTH)
                assertThat(fieldName).isEqualTo("options.gtin")
            }
        }
        val validatedData = validatedOptionDataBuilder.build()
        assertThat(validatedData.globalTradeItemNumber).isNull()
    }

    @Test
    fun `should throw GTIN_NON_NUMERIC if gtin is non-numeric`() {
        val nonNumericGtin = "01234567890A" // Valid length, but contains 'A'
        val productOptionUpdate = BrandProductOptionUpdate(gtin = nonNumericGtin)
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
        )

        assertThat(errors).singleElement().satisfies { error ->
            with(error) {
                assertThat(type).isEqualTo(ProductValidationException.Type.GTIN_NON_NUMERIC)
                assertThat(fieldName).isEqualTo("options.gtin")
            }
        }
        val validatedData = validatedOptionDataBuilder.build()
        assertThat(validatedData.globalTradeItemNumber).isNull()
    }

    @Test
    fun `should throw GTIN_INVALID_CHECK_DIGIT if gtin has invalid check digit`() {
        val invalidCheckDigitGtin = "012345678904" // Valid length, numeric, but wrong check digit (should be 5)
        val productOptionUpdate = BrandProductOptionUpdate(gtin = invalidCheckDigitGtin)
        val validatedOptionDataBuilder = ValidatedProductOptionData.Builder(
            option = productOptionUpdate,
            updateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
        )

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS,
            productOptionUpdateMask = GTIN_ONLY_PRODUCT_OPTION_MASK,
            productUpdateMask = ALL_PRODUCT_FIELDS_MASK,
            validatedProductOptionDataBuilder = validatedOptionDataBuilder,
        )

        assertThat(errors).singleElement().satisfies { error ->
            with(error) {
                assertThat(type).isEqualTo(ProductValidationException.Type.GTIN_INVALID_CHECK_DIGIT)
                assertThat(fieldName).isEqualTo("options.gtin")
            }
        }
        val validatedData = validatedOptionDataBuilder.build()
        assertThat(validatedData.globalTradeItemNumber).isNull()
    }
}
