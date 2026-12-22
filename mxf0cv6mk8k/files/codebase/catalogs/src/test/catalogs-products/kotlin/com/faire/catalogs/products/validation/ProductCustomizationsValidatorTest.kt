package com.faire.catalogs.products.validation

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.catalogs.products.service.ProductValidator.ValidationFor
import com.faire.catalogs.products.validation.metrics.CustomizationProductLevelValidationMetric
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.CustomizationTypeLabel
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.FailureReason
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.Labels
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric.Outcome
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.protos.fieldmask.FieldMaskTree
import com.faire.core.protos.fieldmask.MessageWithUpdateMaskBuilder
import com.faire.persistence.ReadSession
import com.faire.product.CustomizationFieldsSettings.MAX_ACTIVE_CUSTOMIZATION_FIELDS
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_FIELD_NAME_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS
import com.faire.product.exceptions.ProductValidationException.Type.INVALID_CUSTOMIZATION_MAX_CHARS
import com.faire.product.exceptions.ProductValidationException.Type.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationV2
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.product.BrandProductUpdate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.PRODUCT_EDITOR)
@ExtendWith(TestMetricsExtension::class)
internal class ProductCustomizationsValidatorTest : ProductCustomizationsValidatorBaseTest() {
    private val nonZeroCharge = moneyOf(5_00L, USD)
    private val zeroUsaAdditionalCharge = ProductCustomizationAdditionalCharge(
        additionalCharge = moneyOf(0L, USD),
        geoConstraint = USA_GEOCONSTRAINT,
    )
    private val nonZeroUsaAdditionalCharge = ProductCustomizationAdditionalCharge(
        additionalCharge = nonZeroCharge,
        geoConstraint = USA_GEOCONSTRAINT,
    )
    private val validV2TextCustomization = ProductCustomizationV2(
        active = true,
        type = CustomizationType.TEXT,
        fieldName = textFieldName,
    )

    @Test
    fun `empty result if customizations are not being updated`() {
        val (productUpdate, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::name).withValue("new name")
            .build()

        assertThat(validator.validate(productUpdate, FieldMaskTree.create(updateMask))).isEmpty()
    }

    @Test
    fun `empty result if all customizations are inactive`() {
        val customizations = listOf(
            ProductCustomization(active = false),
            ProductCustomization(active = false),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
        validateAndAssertWithMask(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `empty result if active customizations don't have retailerInputMaxChars set`() {
        val customizations = listOf(ProductCustomization(fieldName = textFieldName, active = true), ProductCustomization(fieldName = textFieldName, active = false))

        validateAndAssert(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
        validateAndAssertWithMask(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `error is returned if active customizations have invalid retailerInputMaxChars`() {
        val customizations1 = listOf(ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 0))
        val customizations2 = listOf(ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = -1))
        val customizations3 = listOf(ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 1025))

        validateAndAssert(customizations1, minOrderQuantity = null) { assertOnlyInvalidMaxCharsError(it) }
        validateAndAssert(customizations2, minOrderQuantity = null) { assertOnlyInvalidMaxCharsError(it) }
        validateAndAssert(customizations3, minOrderQuantity = null) { assertOnlyInvalidMaxCharsError(it) }
        validateAndAssertWithMask(customizations1, minOrderQuantity = null) { assertOnlyInvalidMaxCharsError(it) }
        validateAndAssertWithMask(customizations2, minOrderQuantity = null) { assertOnlyInvalidMaxCharsError(it) }
        validateAndAssertWithMask(customizations3, minOrderQuantity = null) { assertOnlyInvalidMaxCharsError(it) }
    }

    @Test
    fun `empty result if all active customizations have valid retailerInputMaxChars`() {
        val customizations = listOf(
            ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 1),
            ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 100),
            ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 1024),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
        validateAndAssertWithMask(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `error is returned if minOrderQuantity of active customization is not same as product's minOrderQuantity`() {
        val productMinOrderQuantity: Long = 2
        val customizations = listOf(
            ProductCustomization(fieldName = textFieldName, minOrderQuantity = 3, active = true, required = true),
            ProductCustomization(fieldName = textFieldName, minOrderQuantity = 2, active = true, required = true),
        )

        validateAndAssert(customizations, productMinOrderQuantity) { assertOnlyMinOrderQuantityError(it) }
        validateAndAssertWithMask(customizations, productMinOrderQuantity) { assertOnlyMinOrderQuantityError(it) }
    }

    @Test
    fun `empty result if minOrderQuantity of active customizations is same as product's minOrderQuantity`() {
        val productMinOrderQuantity: Long = 2
        val customizations = listOf(
            ProductCustomization(fieldName = textFieldName, minOrderQuantity = 2, active = true, required = true),
            ProductCustomization(fieldName = textFieldName, minOrderQuantity = 2, active = true, required = true),
        )

        validateAndAssert(customizations, minOrderQuantity = productMinOrderQuantity) { assertThat(it).isEmpty() }
        validateAndAssertWithMask(
            customizations,
            minOrderQuantity = productMinOrderQuantity,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `error is returned if active required customization has non-zero additional charge`() {
        val customizations = listOf(
            ProductCustomization(
                fieldName = textFieldName,
                active = true,
                required = true,
                additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            ),
            ProductCustomization(fieldName = textFieldName, active = true, required = true),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertOnlyRequiredCustomizationChargeError(it) }
        validateAndAssertWithMask(customizations, minOrderQuantity = null) {
            assertOnlyRequiredCustomizationChargeError(it)
        }
    }

    @Test
    fun `empty result if required customization has zero additional charge`() {
        val customizations = listOf(
            ProductCustomization(
                fieldName = textFieldName,
                active = true,
                required = true,
                additionalCharges = listOf(zeroUsaAdditionalCharge),
            ),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
        validateAndAssertWithMask(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `empty result if required customization only has non-zero legacy additionalCharge`() {
        val customizations = listOf(
            ProductCustomization(
                fieldName = textFieldName,
                active = true,
                required = true,
                additionalCharge = nonZeroCharge,
            ),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
        validateAndAssertWithMask(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `error is returned if required customization without active flag has non-zero additional charge`() {
        val customizations = listOf(
            ProductCustomization(
                required = true,
                additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            ),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertOnlyRequiredCustomizationChargeError(it) }
    }

    @Test
    fun `empty result if inactive required customization has non-zero additional charge`() {
        val customizations = listOf(
            ProductCustomization(
                active = false,
                required = true,
                additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            ),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `empty result if optional customization has non-zero additional charge`() {
        val customizations = listOf(
            ProductCustomization(
                fieldName = textFieldName,
                active = true,
                required = false,
                additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            ),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `error is returned if a required v2 write has non-zero additionalCharges`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName)),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null) { assertOnlyRequiredCustomizationChargeError(it) }
    }

    @Test
    fun `error is returned if a required v2 write has non-zero additionalCharges and a field without active flag`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2()),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null) { assertOnlyRequiredCustomizationChargeError(it) }
    }

    @Test
    fun `empty result if a required v2 write only has non-zero additionalCharge projection`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharge = nonZeroCharge,
            customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName)),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `empty result if a required v2 write has zero additionalCharges`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(zeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName)),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `empty result if a required v2 write has non-zero additionalCharges but no active fields`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = false)),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `empty result if an optional v2 write has non-zero additionalCharges`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = false,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName)),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null) { assertThat(it).isEmpty() }
    }

    @Test
    fun `multiple errors if active customizations have invalid retailerInputMaxChars and non-matching minOrderQuantity`() {
        val productMinOrderQuantity: Long = 2
        val customizations = listOf(
            ProductCustomization(fieldName = textFieldName, active = true, required = true, retailerInputMaxChars = 1030, minOrderQuantity = 3),
        )

        validateAndAssert(customizations, minOrderQuantity = productMinOrderQuantity) { errors ->
            assertThat(errors).hasSize(2)
            assertInvalidMaxCharsError(errors[0])
            assertMinOrderQuantityError(errors[1])
        }
        validateAndAssertWithMask(customizations, minOrderQuantity = productMinOrderQuantity) { errors ->
            assertThat(errors).hasSize(2)
            assertInvalidMaxCharsError(errors[0])
            assertMinOrderQuantityError(errors[1])
        }
    }

    @Test
    fun `error is returned if a required v2 write's minOrderQuantity is not the product's minOrderQuantity`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            minOrderQuantity = 3,
            customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName), ProductCustomizationV2(active = true, fieldName = textFieldName)),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = 2) { assertOnlyMinOrderQuantityError(it) }
    }

    @Test
    fun `when both customizations and customizationsV2 are sent, v2 is used for validation`() {
        val productUpdate = BrandProductUpdate(
            brandToken = brandToken.id,
            customizations = listOf(ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 0)),
            customizationsV2 = ProductCustomizationsV2(
                customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName, retailerInputMaxChars = 10)),
            ),
        )

        assertThat(validator.validate(productUpdate, FieldMaskTree.allFields())).isEmpty()
    }

    @Test
    fun `when both customizations and customizationsV2 are sent, invalid v2 is still rejected`() {
        val productUpdate = BrandProductUpdate(
            brandToken = brandToken.id,
            customizations = listOf(ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 10)),
            customizationsV2 = ProductCustomizationsV2(
                customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName, retailerInputMaxChars = 0)),
            ),
        )

        assertOnlyInvalidMaxCharsError(validator.validate(productUpdate, FieldMaskTree.allFields()))
    }

    @Test
    fun `empty result if a required v2 write's minOrderQuantity is the product's minOrderQuantity`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            minOrderQuantity = 2,
            customizations = listOf(ProductCustomizationV2(active = true, fieldName = textFieldName), ProductCustomizationV2(active = true, fieldName = textFieldName)),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = 2) { assertThat(it).isEmpty() }
    }

    @Test
    fun `required v2 charge records a product-level rejection without rejecting the valid field`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            customizations = listOf(validV2TextCustomization),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null, brandTokenValue = brandToken.id) {
            assertOnlyRequiredCustomizationChargeError(it)
        }

        assertProductLevelRejection(
            CustomizationProductLevelValidationMetric.FailureReason.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION,
        )
        assertTextCustomizationAcceptedOnce()
    }

    @Test
    fun `required v2 minOrderQuantity mismatch records a product-level rejection without rejecting the valid field`() {
        val customizationsV2 = ProductCustomizationsV2(
            required = true,
            minOrderQuantity = 3,
            customizations = listOf(validV2TextCustomization),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = 2, brandTokenValue = brandToken.id) {
            assertOnlyMinOrderQuantityError(it)
        }

        assertProductLevelRejection(
            CustomizationProductLevelValidationMetric.FailureReason.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION,
        )
        assertTextCustomizationAcceptedOnce()
    }

    @Test
    fun `required v1 charge is recorded as a field-level rejection`() {
        val customizations = listOf(
            ProductCustomization(
                fieldName = textFieldName,
                active = true,
                required = true,
                type = CustomizationType.TEXT,
                additionalCharges = listOf(nonZeroUsaAdditionalCharge),
            ),
        )

        validateAndAssert(customizations, minOrderQuantity = null) { assertOnlyRequiredCustomizationChargeError(it) }

        assertThatMetric(CustomizationProductWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue Outcome.REJECTED,
                Labels.FAILURE_REASON withValue FailureReason.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION,
                Labels.CUSTOMIZATION_TYPE withValue CustomizationTypeLabel.TEXT,
            )
            .hasCountOf(1)
        assertThatMetric(CustomizationProductLevelValidationMetric)
            .withLabels(CustomizationProductLevelValidationMetric.Labels.FAILURE_REASON.withAnyValue)
            .recordedNoMetrics()
    }

    @Test
    fun `flag on rejects a v2 LIST field without fieldName`() {
        val customizationsV2 = ProductCustomizationsV2(
            customizations = listOf(
                ProductCustomizationV2(
                    active = true,
                    type = CustomizationType.LIST,
                    allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
                ),
            ),
        )

        validateV2AndAssert(customizationsV2, minOrderQuantity = null, brandTokenValue = brandToken.id) { errors ->
            assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING)
        }
    }

    @Test
    fun `flag on rejects TEXT with allowed values`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = textFieldName,
                retailerInputMaxChars = 10,
                allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES) }
    }

    @Test
    fun `flag on rejects TEXT with accepted file types`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = textFieldName,
                retailerInputMaxChars = 10,
                acceptedFileTypes = listOf(fileTypePng),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES) }
    }

    @Test
    fun `flag on validates LIST happy path`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = listFieldName,
                allowedValues = listOf(
                    ProductCustomizationAllowedValue(value_ = listOptionBlue),
                    ProductCustomizationAllowedValue(value_ = listOptionRed),
                ),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects LIST without fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on rejects LIST without allowed values`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = listFieldName,
                allowedValues = listOf(),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ALLOWED_VALUES_REQUIRED) }
    }

    @Test
    fun `flag on rejects LIST with duplicate allowed values`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = listFieldName,
                allowedValues = listOf(
                    ProductCustomizationAllowedValue(value_ = listOptionBlue),
                    ProductCustomizationAllowedValue(value_ = listOptionBlue),
                ),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES) }
    }

    @Test
    fun `flag on rejects LIST with blank allowed value`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = listFieldName,
                allowedValues = listOf(
                    ProductCustomizationAllowedValue(value_ = listOptionBlue),
                    ProductCustomizationAllowedValue(value_ = ""),
                ),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ALLOWED_VALUES_REQUIRED) }
    }

    @Test
    fun `flag on rejects LIST with null allowed value`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = listFieldName,
                allowedValues = listOf(
                    ProductCustomizationAllowedValue(value_ = listOptionBlue),
                    ProductCustomizationAllowedValue(value_ = null),
                ),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ALLOWED_VALUES_REQUIRED) }
    }

    @Test
    fun `flag on rejects LIST with accepted file types`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.LIST,
                fieldName = listFieldName,
                allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
                acceptedFileTypes = listOf(fileTypePng),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES) }
    }

    @Test
    fun `flag on validates IMAGE happy path`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.IMAGE,
                fieldName = imageFieldName,
                acceptedFileTypes = listOf(fileTypePng, fileTypeJpg),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects IMAGE without fieldName`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.IMAGE,
                acceptedFileTypes = listOf(fileTypePng),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_FIELD_NAME_MISSING) }
    }

    @Test
    fun `flag on rejects IMAGE with blank accepted file type`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.IMAGE,
                fieldName = imageFieldName,
                acceptedFileTypes = listOf(fileTypePng, ""),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED) }
    }

    @Test
    fun `flag on rejects IMAGE without accepted file types`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.IMAGE,
                fieldName = imageFieldName,
                acceptedFileTypes = listOf(),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED) }
    }

    @Test
    fun `flag on rejects IMAGE with allowed values`() {
        val customizations = listOf(
            ProductCustomization(
                active = true,
                type = CustomizationType.IMAGE,
                fieldName = imageFieldName,
                acceptedFileTypes = listOf(fileTypePng),
                allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES) }
    }

    @Test
    fun `flag on allows five active customizations`() {
        val customizations = activeTextCustomizations(5)

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `flag on rejects more than five active customizations`() {
        val customizations = activeTextCustomizations(6)

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS) }
    }

    @Test
    fun `flag on does not load product customizations when product token is absent`() {
        var transactorCallCount = 0
        var fetchCount = 0
        every {
            transactor.callPrimaryReadOnly<Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>(any(), any())
        } answers {
            transactorCallCount++
            secondArg<(ReadSession) -> Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>()
                .invoke(mockk(relaxed = true))
        }
        every { productFetcher.findByTokenForBrand(any(), any(), any(), any()) } answers {
            fetchCount++
            null
        }

        validateAndAssert(
            customizations = listOf(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.TEXT,
                    fieldName = textFieldName,
                    retailerInputMaxChars = 10,
                ),
            ),
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }

        assertThat(transactorCallCount).isEqualTo(0)
        assertThat(fetchCount).isEqualTo(0)
    }

    @Test
    fun `flag on rejects conversion from TEXT to IMAGE without accepted file types`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.TEXT,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                type = CustomizationType.IMAGE,
                fieldName = imageFieldName,
                acceptedFileTypes = listOf(),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED) }
    }

    @Test
    fun `flag on rejects conversion from TEXT to LIST without allowed values`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.TEXT,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                type = CustomizationType.LIST,
                fieldName = listFieldName,
                allowedValues = listOf(),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_ALLOWED_VALUES_REQUIRED) }
    }

    @Test
    fun `flag on partial IMAGE update without type or fieldName resolves persisted IMAGE type`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.IMAGE,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                acceptedFileTypes = listOf(fileTypePng),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { errors -> assertThat(errors).isEmpty() }
    }

    @Test
    fun `flag on partial LIST update without type or fieldName resolves persisted LIST type`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.LIST,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                allowedValues = listOf(
                    ProductCustomizationAllowedValue(value_ = listOptionBlue),
                ),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { errors -> assertThat(errors).isEmpty() }
    }

    @Test
    fun `flag on partial update rejects accepted file types when persisted type lookup misses`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        mockPersistedCustomizationTypeLookupMiss(productToken)

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                acceptedFileTypes = listOf(fileTypePng),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES) }
    }

    @Test
    fun `flag on allows token-only allowed value reorder`() {
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        val productToken = Token.generate<PRODUCT>()
        val allowedValueToken1 = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        val allowedValueToken2 = Token.generate<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>()
        mockPersistedCustomizationType(
            productToken = productToken,
            customizationToken = customizationToken,
            persistedType = CustomizationType.LIST,
        )

        val customizations = listOf(
            ProductCustomization(
                token = customizationToken.id,
                active = true,
                fieldName = listFieldName,
                allowedValues = listOf(
                    ProductCustomizationAllowedValue(token = allowedValueToken2.id),
                    ProductCustomizationAllowedValue(token = allowedValueToken1.id),
                ),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `inactive customizations skip shape checks when flag is on`() {
        val customizations = listOf(
            ProductCustomization(
                active = false,
                type = CustomizationType.LIST,
                allowedValues = listOf(),
            ),
            ProductCustomization(
                active = false,
                type = CustomizationType.IMAGE,
                acceptedFileTypes = listOf(),
            ),
        )

        validateAndAssert(
            customizations = customizations,
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }
    }

    @Test
    fun `records a max chars rejection with an untyped customization as UNKNOWN`() {
        validateAndAssert(
            customizations = listOf(ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 0)),
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertOnlyInvalidMaxCharsError(it) }

        assertOnlyRecorded(
            Outcome.REJECTED,
            FailureReason.INVALID_CUSTOMIZATION_MAX_CHARS,
            CustomizationTypeLabel.UNKNOWN,
        )
    }

    @Test
    fun `records a MOQ mismatch rejection only for the mismatched required customization`() {
        validateAndAssert(
            customizations = listOf(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    fieldName = textFieldName,
                    minOrderQuantity = 3,
                    active = true,
                    required = true,
                ),
                ProductCustomization(
                    type = CustomizationType.LIST,
                    fieldName = listFieldName,
                    allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
                    minOrderQuantity = 2,
                    active = true,
                    required = true,
                ),
            ),
            minOrderQuantity = 2,
            brandToken = brandToken.id,
        ) { assertOnlyMinOrderQuantityError(it) }

        assertRecorded(
            Outcome.REJECTED,
            FailureReason.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION,
            CustomizationTypeLabel.TEXT,
        )
        assertRecorded(Outcome.ACCEPTED, FailureReason.NONE, CustomizationTypeLabel.LIST)
    }

    @Test
    fun `records a too many active fields rejection for each active customization`() {
        validateAndAssert(
            customizations = activeTextCustomizations(6),
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { errors -> assertOnlyErrorType(errors, CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS) }

        assertOnlyRecorded(
            Outcome.REJECTED,
            FailureReason.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS,
            CustomizationTypeLabel.TEXT,
            count = 6,
        )
    }

    @Test
    fun `records each shape rejection against the customization's type`() {
        every { settings.get(MAX_ACTIVE_CUSTOMIZATION_FIELDS) } returns 10
        val cases = listOf(
            Triple(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.TEXT,
                    fieldName = textFieldName,
                    acceptedFileTypes = listOf(fileTypePng),
                ),
                FailureReason.CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES,
                CustomizationTypeLabel.TEXT,
            ),
            Triple(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.LIST,
                    allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
                ),
                FailureReason.CUSTOMIZATION_FIELD_NAME_MISSING,
                CustomizationTypeLabel.LIST,
            ),
            Triple(
                ProductCustomization(active = true, type = CustomizationType.LIST, fieldName = listFieldName),
                FailureReason.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED,
                CustomizationTypeLabel.LIST,
            ),
            Triple(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.LIST,
                    fieldName = listFieldName,
                    allowedValues = listOf(
                        ProductCustomizationAllowedValue(value_ = listOptionBlue),
                        ProductCustomizationAllowedValue(value_ = listOptionBlue),
                    ),
                ),
                FailureReason.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES,
                CustomizationTypeLabel.LIST,
            ),
            Triple(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.IMAGE,
                    fieldName = imageFieldName,
                    acceptedFileTypes = listOf(fileTypePng),
                    allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
                ),
                FailureReason.CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES,
                CustomizationTypeLabel.IMAGE,
            ),
            Triple(
                ProductCustomization(active = true, type = CustomizationType.IMAGE, fieldName = imageFieldName),
                FailureReason.CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED,
                CustomizationTypeLabel.IMAGE,
            ),
        )

        validateAndAssert(
            customizations = cases.map { it.first },
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).hasSize(cases.size) }

        for ((_, failureReason, customizationType) in cases) {
            assertThatMetric(CustomizationProductWriteValidationMetric)
                .withLabels(
                    Labels.OUTCOME withValue Outcome.REJECTED,
                    Labels.FAILURE_REASON withValue failureReason,
                    Labels.CUSTOMIZATION_TYPE withValue customizationType,
                )
                .hasCountOf(1)
        }
        assertThatMetric(CustomizationProductWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue Outcome.ACCEPTED,
                Labels.FAILURE_REASON withValue FailureReason.NONE,
                Labels.CUSTOMIZATION_TYPE.withAnyValue,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `records an accepted LIST customization`() {
        validateAndAssert(
            customizations = listOf(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.LIST,
                    fieldName = listFieldName,
                    allowedValues = listOf(ProductCustomizationAllowedValue(value_ = listOptionBlue)),
                ),
                ProductCustomization(active = false, type = CustomizationType.IMAGE),
            ),
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertThat(it).isEmpty() }

        assertOnlyRecorded(Outcome.ACCEPTED, FailureReason.NONE, CustomizationTypeLabel.LIST)
    }

    @Test
    fun `does not record a customization rejected for max chars as accepted by the shape checks`() {
        validateAndAssert(
            customizations = listOf(
                ProductCustomization(
                    active = true,
                    type = CustomizationType.TEXT,
                    fieldName = textFieldName,
                    retailerInputMaxChars = 0,
                ),
            ),
            minOrderQuantity = null,
            brandToken = brandToken.id,
        ) { assertOnlyInvalidMaxCharsError(it) }

        assertOnlyRecorded(
            Outcome.REJECTED,
            FailureReason.INVALID_CUSTOMIZATION_MAX_CHARS,
            CustomizationTypeLabel.TEXT,
        )
    }

    @Test
    fun `records a max chars rejection on a partial update against the persisted type`() {
        val productToken = Token.generate<PRODUCT>()
        val customizationToken = Token.generate<PRODUCT_CUSTOMIZATION>()
        mockPersistedCustomizationType(productToken, customizationToken, CustomizationType.LIST)

        validateAndAssert(
            customizations = listOf(
                ProductCustomization(token = customizationToken.id, active = true, retailerInputMaxChars = 0),
            ),
            minOrderQuantity = null,
            brandToken = brandToken.id,
            productToken = productToken.id,
        ) { assertOnlyInvalidMaxCharsError(it) }

        assertOnlyRecorded(
            Outcome.REJECTED,
            FailureReason.INVALID_CUSTOMIZATION_MAX_CHARS,
            CustomizationTypeLabel.LIST,
        )
    }

    @Test
    fun `does not record post-update validation of an already written product`() {
        val productUpdate = BrandProductUpdate(
            customizations = listOf(ProductCustomization(fieldName = textFieldName, active = true, retailerInputMaxChars = 0)),
            brandToken = brandToken.id,
        )

        val errors = validator.validate(productUpdate, FieldMaskTree.allFields(), ValidationFor.POST_UPDATE)

        assertOnlyInvalidMaxCharsError(errors)
        assertThatMetric(CustomizationProductWriteValidationMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun mockPersistedCustomizationTypeLookupMiss(productToken: Token<PRODUCT>) {
        every {
            transactor.callPrimaryReadOnly<Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>(any(), any())
        } answers {
            val readSession = mockk<ReadSession>(relaxed = true)
            every {
                productFetcher.findByTokenForBrand(readSession, productToken, brandToken, false)
            } returns null
            secondArg<(ReadSession) -> Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>>().invoke(readSession)
        }
    }

    private fun activeTextCustomizations(count: Int): List<ProductCustomization> {
        return List(count) {
            ProductCustomization(
                active = true,
                type = CustomizationType.TEXT,
                fieldName = textFieldName,
                retailerInputMaxChars = 10,
            )
        }
    }

    private fun validateV2AndAssert(
        customizationsV2: ProductCustomizationsV2,
        minOrderQuantity: Long?,
        brandTokenValue: String? = this.brandToken.id,
        assertProvider: (BrandProductUpdateValidationErrors) -> Unit,
    ) {
        val productUpdate = BrandProductUpdate(
            customizationsV2 = customizationsV2,
            minOrderQuantity = minOrderQuantity,
            brandToken = brandTokenValue,
        )
        assertProvider(validator.validate(productUpdate, FieldMaskTree.allFields()))
    }

    private fun validateAndAssertWithMask(
        customizations: List<ProductCustomization>,
        minOrderQuantity: Long?,
        assertProvider: (BrandProductUpdateValidationErrors) -> Unit,
    ) {
        val (productUpdateWithMask, updateMask) = MessageWithUpdateMaskBuilder(BrandProductUpdate())
            .addProperty(BrandProductUpdate::customizations).withValue(customizations)
            .addProperty(BrandProductUpdate::minOrderQuantity).withValue(minOrderQuantity)
            .build()
        val errors = validator.validate(productUpdateWithMask, FieldMaskTree.create(updateMask))
        assertProvider(errors)
    }

    private fun assertOnlyInvalidMaxCharsError(errors: BrandProductUpdateValidationErrors) {
        assertThat(errors).singleElement().satisfies(::assertInvalidMaxCharsError)
    }

    private fun assertInvalidMaxCharsError(error: ProductValidationException) {
        assertThat(error.fieldName).isEqualTo("customizations")
        assertThat(error.type).isEqualTo(INVALID_CUSTOMIZATION_MAX_CHARS)
    }

    private fun assertOnlyMinOrderQuantityError(errors: BrandProductUpdateValidationErrors) {
        assertThat(errors).singleElement().satisfies(::assertMinOrderQuantityError)
    }

    private fun assertMinOrderQuantityError(error: ProductValidationException) {
        assertThat(error.fieldName).isEqualTo("customizations")
        assertThat(error.type).isEqualTo(MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION)
    }

    private fun assertOnlyRequiredCustomizationChargeError(errors: BrandProductUpdateValidationErrors) {
        assertThat(errors).singleElement().satisfies(::assertRequiredCustomizationChargeError)
    }

    private fun assertRequiredCustomizationChargeError(error: ProductValidationException) {
        with(error) {
            assertThat(fieldName).isEqualTo("customizations")
            assertThat(type).isEqualTo(CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION)
        }
    }

    private fun assertProductLevelRejection(failureReason: CustomizationProductLevelValidationMetric.FailureReason) {
        assertThatMetric(CustomizationProductLevelValidationMetric)
            .withLabels(CustomizationProductLevelValidationMetric.Labels.FAILURE_REASON withValue failureReason)
            .hasCountOf(1)
    }

    private fun assertTextCustomizationAcceptedOnce() {
        assertThatMetric(CustomizationProductWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue Outcome.ACCEPTED,
                Labels.FAILURE_REASON withValue FailureReason.NONE,
                Labels.CUSTOMIZATION_TYPE withValue CustomizationTypeLabel.TEXT,
            )
            .hasCountOf(1)
        assertThatMetric(CustomizationProductWriteValidationMetric)
            .withLabels(
                Labels.OUTCOME withValue Outcome.REJECTED,
                Labels.FAILURE_REASON.withAnyValue,
                Labels.CUSTOMIZATION_TYPE.withAnyValue,
            )
            .recordedNoMetrics()
    }
}
