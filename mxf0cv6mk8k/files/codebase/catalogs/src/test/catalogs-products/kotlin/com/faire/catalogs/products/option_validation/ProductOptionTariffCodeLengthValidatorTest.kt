package com.faire.catalogs.products.option_validation

import com.faire.catalogs.products.option_validation.service.BrandProductOptionUpdateValidator.ProductUpdateDetails
import com.faire.catalogs.products.option_validation.service.ProductOptionTariffCodeLengthValidator
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.localization.NoopStringTranslator
import com.faire.product.ProductOptionDatabaseConstraints.TARIFF_CODE_MAX_LENGTH
import com.faire.product.exceptions.ProductValidationException.Type.OPTION_TARIFF_CODE_TOO_LONG
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val DEFAULT_PRODUCT_UPDATE_DETAILS_FOR_TARIFF_TEST = ProductUpdateDetails(
    brandToken = "b_123".toToken(),
    preorderable = false,
    lifecycleState = Product.LifecycleState.DRAFT,
    merchandisingType = Product.MerchandisingType.REGULAR,
    state = null,
    keepActivePastOrderByDate = null,
)

private val ALL_PRODUCT_OPTION_FIELDS_MASK_FOR_TARIFF = FieldMaskTree.allFields<BrandProductOptionUpdate>()
private val EMPTY_PRODUCT_UPDATE_MASK_FOR_TARIFF =
    FieldMaskTree.create<BrandProductUpdate>(MessageWithUpdateMaskBuilder(BrandProductUpdate()).build().second)

@TagProductArea(ProductArea.TARIFF_CODES)
internal class ProductOptionTariffCodeLengthValidatorTest {

    private val validator = ProductOptionTariffCodeLengthValidator(NoopStringTranslator()).testProxy()

    @Test
    fun `should produce no errors if tariffCode is null`() {
        val productOptionUpdate = BrandProductOptionUpdate()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS_FOR_TARIFF_TEST,
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK_FOR_TARIFF,
            productUpdateMask = EMPTY_PRODUCT_UPDATE_MASK_FOR_TARIFF,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should produce no errors if tariffCode is not in update mask`() {
        val (productOptionUpdate, productOptionUpdateMask) =
            MessageWithUpdateMaskBuilder(BrandProductOptionUpdate(tariffCode = "12345"))
                .addProperty(BrandProductOptionUpdate::brandCode)
                .withValue("sku")
                .build()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS_FOR_TARIFF_TEST,
            productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
            productUpdateMask = EMPTY_PRODUCT_UPDATE_MASK_FOR_TARIFF,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should produce no errors if tariffCode is an empty string`() {
        val productOptionUpdate = BrandProductOptionUpdate(tariffCode = "")

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS_FOR_TARIFF_TEST,
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK_FOR_TARIFF,
            productUpdateMask = EMPTY_PRODUCT_UPDATE_MASK_FOR_TARIFF,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should produce no errors if tariffCode has valid length`() {
        val validTariffCode = "A".repeat(TARIFF_CODE_MAX_LENGTH)
        val productOptionUpdate = BrandProductOptionUpdate(tariffCode = validTariffCode)

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS_FOR_TARIFF_TEST,
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK_FOR_TARIFF,
            productUpdateMask = EMPTY_PRODUCT_UPDATE_MASK_FOR_TARIFF,
        )
        assertThat(errors).isEmpty()
    }

    @Test
    fun `should produce OPTION_TARIFF_CODE_TOO_LONG error if tariffCode is too long`() {
        val overlyLongTariffCode = "A".repeat(TARIFF_CODE_MAX_LENGTH + 1)
        val productOptionUpdate = BrandProductOptionUpdate(tariffCode = overlyLongTariffCode)

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS_FOR_TARIFF_TEST,
            productOptionUpdateMask = ALL_PRODUCT_OPTION_FIELDS_MASK_FOR_TARIFF,
            productUpdateMask = EMPTY_PRODUCT_UPDATE_MASK_FOR_TARIFF,
        )

        assertThat(errors).singleElement().satisfies { error ->
            assertThat(error.type).isEqualTo(OPTION_TARIFF_CODE_TOO_LONG)
            assertThat(error.fieldName).isEqualTo("options.tariffCode")
            assertThat(error.debugMessage).contains(overlyLongTariffCode)
            assertThat(error.debugMessage).contains(TARIFF_CODE_MAX_LENGTH.toString())
        }
    }

    @Test
    fun `should produce no errors if tariffCode field is in mask but value is default empty string`() {
        val (productOptionUpdate, productOptionUpdateMask) =
            MessageWithUpdateMaskBuilder(BrandProductOptionUpdate())
                .addProperty(BrandProductOptionUpdate::tariffCode)
                .withValue("")
                .build()

        val errors = validator.validate(
            productOptionUpdate = productOptionUpdate,
            productUpdateDetails = DEFAULT_PRODUCT_UPDATE_DETAILS_FOR_TARIFF_TEST,
            productOptionUpdateMask = FieldMaskTree.create(productOptionUpdateMask),
            productUpdateMask = EMPTY_PRODUCT_UPDATE_MASK_FOR_TARIFF,
        )
        assertThat(errors).isEmpty()
    }
}
