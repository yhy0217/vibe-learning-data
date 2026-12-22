package com.faire.catalogs.products.validation.service

import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization.Companion.MAX_RETAILER_INPUT_CHARS
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.service.ProductValidator.ValidationFor
import com.faire.catalogs.products.validation.metrics.CustomizationProductLevelValidationMetric
import com.faire.catalogs.products.validation.metrics.CustomizationProductWriteValidationMetric
import com.faire.catalogs.products.validation.metrics.CustomizationWriteShapeMetric
import com.faire.catalogs.products.validation.metrics.CustomizationWriteShapeMetric.Consistency
import com.faire.catalogs.products.validation.metrics.CustomizationWriteShapeMetric.Input
import com.faire.catalogs.products.validation.service.BrandProductUpdateValidator.BrandProductUpdateValidationErrors
import com.faire.catalogs.products.validation.service.ValidatedProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ProductCustomizationsV2Converter
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.CustomizationFieldsSettings.MAX_ACTIVE_CUSTOMIZATION_FIELDS
import com.faire.product.CustomizationFieldsSettings.MAX_CUSTOMIZATION_FIELD_NAME_CHARS
import com.faire.product.CustomizationFieldsSettings.MAX_CUSTOMIZATION_INSTRUCTIONS_CHARS
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICES
import com.faire.product.CustomizationFieldsSettings.MAX_LIST_CUSTOMIZATION_CHOICE_CHARS
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ALLOWED_VALUES_REQUIRED
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_FIELD_NAME_MISSING
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_FIELD_NAME_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_INSTRUCTIONS_TOO_LONG
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS
import com.faire.product.exceptions.ProductValidationException.Type.CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES
import com.faire.product.exceptions.ProductValidationException.Type.INVALID_CUSTOMIZATION_MAX_CHARS
import com.faire.product.exceptions.ProductValidationException.Type.MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS)
@Singleton
internal class ProductCustomizationsValidator @Inject constructor(
    stringTranslator: StringTranslator,
    private val settings: Settings,
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
) : BaseBrandProductUpdateValidator(stringTranslator) {
    override fun validate(
        validationContext: BrandProductUpdateValidator.ValidationContext,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
        validatedProductDataBuilder: ValidatedProductData.Builder,
    ) {
        val updateMask = validationContext.updateMask
        val productUpdate = validationContext.productUpdate

        if (!updateMask.contains(BrandProductUpdate::customizations)) return

        val customizationsV2 = productUpdate.customizationsV2
        if (validationContext.validationFor != ValidationFor.POST_UPDATE) {
            recordWriteShape(productUpdate.customizations, customizationsV2)
        }

        val customizations = (customizationsV2?.let { ProductCustomizationsV2Converter.v2ToV1(it) } ?: productUpdate.customizations)
            .map { it.toCustomizationField() }
        val existingTypeByToken = if (productUpdate.token != null) {
            transactor.callPrimaryReadOnly { session ->
                getExistingCustomizationTypeByToken(session, productUpdate)
            }
        } else {
            mapOf()
        }
        val metricRecorder = ValidationMetricRecorder(
            enabled = validationContext.validationFor != ValidationFor.POST_UPDATE,
            existingTypeByToken = existingTypeByToken,
        )
        val invalidRetailerMaxInputCharsCustomizations = customizations.filter { customization ->
            customization.active == true
                && customization.retailerInputMaxChars != null
                && (customization.retailerInputMaxChars !in 1..MAX_RETAILER_INPUT_CHARS)
        }
        if (invalidRetailerMaxInputCharsCustomizations.isNotEmpty()) {
            metricRecorder.recordRejected(invalidRetailerMaxInputCharsCustomizations, INVALID_CUSTOMIZATION_MAX_CHARS)
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "customizations",
                    type = INVALID_CUSTOMIZATION_MAX_CHARS,
                    localizedMessage = INVALID_CUSTOMIZATION_MAX_CHARS.localizedMessageWithFormatArgs(
                        1,
                        MAX_RETAILER_INPUT_CHARS,
                    ),
                ),
            )
        }

        val minOrderQuantityUpdated = updateMask.contains(BrandProductUpdate::minOrderQuantity)
        val v1MinOrderQuantityMismatches = if (customizationsV2 == null && minOrderQuantityUpdated) {
            findV1MinOrderQuantityMismatches(
                productUpdate.customizations,
                customizations,
                productUpdate.minOrderQuantity,
            )
        } else {
            listOf()
        }
        addRequiredCustomizationViolation(
            type = MOQ_MISMATCH_ON_REQUIRED_CUSTOMIZATION,
            v1Violations = v1MinOrderQuantityMismatches,
            hasV2Violation = customizationsV2 != null
                && minOrderQuantityUpdated
                && hasV2MinOrderQuantityMismatch(customizationsV2, productUpdate.minOrderQuantity),
            metricRecorder = metricRecorder,
            errorsBuilder = errorsBuilder,
        )

        val maxInstructionsChars = settings.get(MAX_CUSTOMIZATION_INSTRUCTIONS_CHARS)
        val invalidInstructionsCustomizations = when {
            customizationsV2 != null -> findV2TooLongInstructions(customizationsV2, customizations, maxInstructionsChars)
            else -> findV1TooLongInstructions(productUpdate.customizations, customizations, maxInstructionsChars)
        }
        if (invalidInstructionsCustomizations.isNotEmpty()) {
            metricRecorder.recordRejected(invalidInstructionsCustomizations, CUSTOMIZATION_INSTRUCTIONS_TOO_LONG)
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "customizations",
                    type = CUSTOMIZATION_INSTRUCTIONS_TOO_LONG,
                    localizedMessage = CUSTOMIZATION_INSTRUCTIONS_TOO_LONG.localizedMessageWithFormatArgs(
                        maxInstructionsChars,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        CUSTOMIZATION_INSTRUCTIONS_TOO_LONG.localizationKey,
                    ),
                ),
            )
        }

        val v1RequiredCustomizationChargeViolations = if (customizationsV2 == null) {
            findV1RequiredCustomizationChargeViolations(productUpdate.customizations, customizations)
        } else {
            listOf()
        }
        addRequiredCustomizationViolation(
            type = CUSTOMIZATION_CHARGE_ON_REQUIRED_CUSTOMIZATION,
            v1Violations = v1RequiredCustomizationChargeViolations,
            hasV2Violation = customizationsV2 != null
                && RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomizationV2(customizationsV2),
            metricRecorder = metricRecorder,
            errorsBuilder = errorsBuilder,
        )

        val alreadyRejectedCustomizations = (
            invalidRetailerMaxInputCharsCustomizations +
                v1MinOrderQuantityMismatches +
                invalidInstructionsCustomizations +
                v1RequiredCustomizationChargeViolations
            ).toSet()

        validateImprovedCustomizationFields(
            customizations = customizations,
            existingTypeByToken = existingTypeByToken,
            alreadyRejectedCustomizations = alreadyRejectedCustomizations,
            metricRecorder = metricRecorder,
            errorsBuilder = errorsBuilder,
        )
    }

    private fun recordWriteShape(
        customizationsV1: List<ProductCustomization>,
        customizationsV2: ProductCustomizationsV2?,
    ) {
        when {
            customizationsV2 != null -> CustomizationWriteShapeMetric.record(Input.V2, Consistency.CONSISTENT)
            customizationsV1.isNotEmpty() -> {
                val conflicts = ProductCustomizationsV2Converter.v1ToV2(customizationsV1).conflicts
                CustomizationWriteShapeMetric.record(
                    input = Input.V1,
                    consistency = if (conflicts.isEmpty()) Consistency.CONSISTENT else Consistency.CONFLICTING,
                )
            }
        }
    }

    private fun findV1MinOrderQuantityMismatches(
        customizationsV1: List<ProductCustomization>,
        customizations: List<CustomizationField>,
        productMinOrderQuantity: Long?,
    ): List<CustomizationField> = customizationsV1.withIndex()
        .filter { (_, customization) ->
            customization.active == true
                && customization.required == true
                && customization.minOrderQuantity != productMinOrderQuantity
        }
        .map { (index, _) -> customizations[index] }

    private fun hasV2MinOrderQuantityMismatch(
        customizationsV2: ProductCustomizationsV2,
        productMinOrderQuantity: Long?,
    ): Boolean = customizationsV2.required == true
        && customizationsV2.customizations.any { it.active == true }
        && customizationsV2.minOrderQuantity != productMinOrderQuantity

    /**
     * Returns the active, required legacy customization fields that charge a fee. Required customizations must be free.
     */
    private fun findV1RequiredCustomizationChargeViolations(
        customizationsV1: List<ProductCustomization>,
        customizations: List<CustomizationField>,
    ): List<CustomizationField> = customizationsV1.asSequence()
        .withIndex()
        .filter { (_, customization) ->
            RequiredCustomizationChargeValidator.hasChargeOnRequiredCustomization(customization)
        }
        .map { (index, _) -> customizations[index] }
        .toList()

    private fun addRequiredCustomizationViolation(
        type: ProductValidationException.Type,
        v1Violations: List<CustomizationField>,
        hasV2Violation: Boolean,
        metricRecorder: ValidationMetricRecorder,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        metricRecorder.recordRejected(v1Violations, type)
        if (hasV2Violation) metricRecorder.recordProductRejected(type)
        if (v1Violations.isNotEmpty() || hasV2Violation) {
            errorsBuilder.add(customizationValidationException(type))
        }
    }

    private fun getExistingCustomizationTypeByToken(
        session: ReadSession,
        productUpdate: BrandProductUpdate,
    ): Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType> {
        val productToken = productUpdate.token?.toToken<PRODUCT>() ?: return mapOf()
        val brandToken = productUpdate.brandToken?.toToken<BRAND>() ?: return mapOf()
        val dbProduct = productFetcher.findByTokenForBrand(
            session = session,
            productToken = productToken,
            brandToken = brandToken,
            includeDeleted = false,
        ) ?: return mapOf()
        return dbProduct.getCustomizationsIncludingInactive().associate { it.token to it.type }
    }

    private fun findV1TooLongInstructions(
        customizationsV1: List<ProductCustomization>,
        customizations: List<CustomizationField>,
        maxInstructionsChars: Int,
    ): List<CustomizationField> = customizationsV1.withIndex()
        .filter { (_, customization) ->
            customization.active == true && customization.instructions.exceedsInstructionsLimit(maxInstructionsChars)
        }
        .map { (index, _) -> customizations[index] }

    private fun findV2TooLongInstructions(
        customizationsV2: ProductCustomizationsV2,
        customizations: List<CustomizationField>,
        maxInstructionsChars: Int,
    ): List<CustomizationField> {
        if (!customizationsV2.instructions.exceedsInstructionsLimit(maxInstructionsChars)) {
            return listOf()
        }
        return listOfNotNull(customizations.firstOrNull { it.active == true } ?: customizations.firstOrNull())
    }

    private fun String?.exceedsInstructionsLimit(maxInstructionsChars: Int): Boolean =
        orEmpty().trim().length > maxInstructionsChars

    private fun validateImprovedCustomizationFields(
        customizations: List<CustomizationField>,
        existingTypeByToken: Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>,
        alreadyRejectedCustomizations: Set<CustomizationField>,
        metricRecorder: ValidationMetricRecorder,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        val maxActiveCustomizationFields = settings.get(MAX_ACTIVE_CUSTOMIZATION_FIELDS)
        val activeCustomizationCount = customizations.count { it.active == true }
        if (activeCustomizationCount > maxActiveCustomizationFields) {
            metricRecorder.recordRejected(
                customizations.filter { it.active == true },
                CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS,
            )
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "customizations",
                    type = CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS,
                    localizedMessage = CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS.localizedMessageWithFormatArgs(
                        maxActiveCustomizationFields,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        CUSTOMIZATION_TOO_MANY_ACTIVE_FIELDS.localizationKey,
                    ),
                ),
            )
            return
        }

        for (customization in customizations) {
            if (customization.active != true) continue

            val persistedType = customization.token?.toToken<PRODUCT_CUSTOMIZATION>()?.let { existingTypeByToken[it] }
            val effectiveType = if (customization.token == null) {
                customization.type ?: CustomizationType.TEXT
            } else {
                customization.type ?: persistedType ?: CustomizationType.TEXT
            }
            val customizationErrorsBuilder = BrandProductUpdateValidationErrors.Builder()
            validateFieldNameLength(customization.fieldName, customizationErrorsBuilder)
            when (effectiveType) {
                CustomizationType.TEXT ->
                    validateTextCustomization(customization, persistedType, customizationErrorsBuilder)
                CustomizationType.LIST ->
                    validateListCustomization(customization, persistedType, customizationErrorsBuilder)
                CustomizationType.IMAGE ->
                    validateImageCustomization(customization, persistedType, customizationErrorsBuilder)
            }
            val customizationErrors = customizationErrorsBuilder.build()
            for (customizationError in customizationErrors) { errorsBuilder.add(customizationError) }

            when {
                customizationErrors.isNotEmpty() -> for (customizationError in customizationErrors) {
                    metricRecorder.recordRejected(customization, customizationError.type)
                }
                customization !in alreadyRejectedCustomizations -> metricRecorder.recordAccepted(customization)
            }
        }
    }

    private fun validateTextCustomization(
        customization: CustomizationField,
        persistedType: CustomizationType?,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        validateFieldName(customization, customization.fieldName, CustomizationType.TEXT, persistedType, errorsBuilder)
        if (customization.allowedValues.isNotEmpty()) {
            errorsBuilder.add(customizationValidationException(CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES))
        }
        if (customization.acceptedFileTypes.isNotEmpty()) {
            errorsBuilder.add(customizationValidationException(CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES))
        }
    }

    private fun validateListCustomization(
        customization: CustomizationField,
        persistedType: CustomizationType?,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        validateFieldName(customization, customization.fieldName, CustomizationType.LIST, persistedType, errorsBuilder)
        val allowedValues = customization.allowedValues
        val requiresAllowedValues = customization.token == null ||
            (customization.type == CustomizationType.LIST && persistedType != CustomizationType.LIST) ||
            allowedValues.isNotEmpty()
        if (requiresAllowedValues) {
            if (allowedValues.isEmpty()) {
                errorsBuilder.add(customizationValidationException(CUSTOMIZATION_ALLOWED_VALUES_REQUIRED))
            } else if (allowedValues.any { it.token == null && it.value_.isNullOrBlank() }) {
                errorsBuilder.add(customizationValidationException(CUSTOMIZATION_ALLOWED_VALUES_REQUIRED))
            } else {
                val trimmedValues = allowedValues.mapNotNull { it.value_?.trim() }.filter { it.isNotEmpty() }
                if (trimmedValues.size != trimmedValues.distinct().size) {
                    errorsBuilder.add(customizationValidationException(CUSTOMIZATION_DUPLICATE_ALLOWED_VALUES))
                }
            }
        }
        val maxListChoices = settings.get(MAX_LIST_CUSTOMIZATION_CHOICES)
        if (allowedValues.size > maxListChoices) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "customizations",
                    type = CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES,
                    localizedMessage = CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES.localizedMessageWithFormatArgs(
                        maxListChoices,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        CUSTOMIZATION_TOO_MANY_ALLOWED_VALUES.localizationKey,
                    ),
                ),
            )
        }
        val maxListChoiceChars = settings.get(MAX_LIST_CUSTOMIZATION_CHOICE_CHARS)
        if (allowedValues.any { (it.value_?.trim()?.length ?: 0) > maxListChoiceChars }) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "customizations",
                    type = CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG,
                    localizedMessage = CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG.localizedMessageWithFormatArgs(
                        maxListChoiceChars,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        CUSTOMIZATION_ALLOWED_VALUE_TOO_LONG.localizationKey,
                    ),
                ),
            )
        }
        if (customization.acceptedFileTypes.isNotEmpty()) {
            errorsBuilder.add(customizationValidationException(CUSTOMIZATION_DISALLOWED_ACCEPTED_FILE_TYPES))
        }
    }

    private fun validateImageCustomization(
        customization: CustomizationField,
        persistedType: CustomizationType?,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        validateFieldName(customization, customization.fieldName, CustomizationType.IMAGE, persistedType, errorsBuilder)
        val acceptedFileTypes = customization.acceptedFileTypes
        val requiresAcceptedFileTypes = customization.token == null ||
            (customization.type == CustomizationType.IMAGE && persistedType != CustomizationType.IMAGE) ||
            acceptedFileTypes.isNotEmpty()
        if (requiresAcceptedFileTypes) {
            if (acceptedFileTypes.isEmpty() || acceptedFileTypes.any { it.isBlank() }) {
                errorsBuilder.add(customizationValidationException(CUSTOMIZATION_ACCEPTED_FILE_TYPES_REQUIRED))
            }
        }
        if (customization.allowedValues.isNotEmpty()) {
            errorsBuilder.add(customizationValidationException(CUSTOMIZATION_DISALLOWED_ALLOWED_VALUES))
        }
    }

    private fun validateFieldName(
        customization: CustomizationField,
        fieldName: String?,
        targetType: CustomizationType,
        persistedType: CustomizationType?,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        if (requiresFieldName(customization, targetType, persistedType) && fieldName.isNullOrBlank()) {
            errorsBuilder.add(customizationValidationException(CUSTOMIZATION_FIELD_NAME_MISSING))
        }
    }

    private fun requiresFieldName(
        customization: CustomizationField,
        targetType: CustomizationType,
        persistedType: CustomizationType?,
    ): Boolean = customization.token == null ||
        (customization.type == targetType && persistedType != targetType)

    private fun validateFieldNameLength(
        fieldName: String?,
        errorsBuilder: BrandProductUpdateValidationErrors.Builder,
    ) {
        if (fieldName.isNullOrBlank()) return
        val maxFieldNameChars = settings.get(MAX_CUSTOMIZATION_FIELD_NAME_CHARS)
        if (fieldName.length > maxFieldNameChars) {
            errorsBuilder.add(
                ProductValidationException(
                    fieldName = "customizations",
                    type = CUSTOMIZATION_FIELD_NAME_TOO_LONG,
                    localizedMessage = CUSTOMIZATION_FIELD_NAME_TOO_LONG.localizedMessageWithFormatArgs(
                        maxFieldNameChars,
                    ),
                    debugMessage = stringTranslator.get(
                        LocaleKey.ENGLISH,
                        CUSTOMIZATION_FIELD_NAME_TOO_LONG.localizationKey,
                    ),
                ),
            )
        }
    }

    private fun customizationValidationException(
        type: ProductValidationException.Type,
    ): ProductValidationException {
        return ProductValidationException(
            fieldName = "customizations",
            type = type,
            debugMessage = stringTranslator.get(LocaleKey.ENGLISH, type.localizationKey),
        )
    }
}

private class ValidationMetricRecorder(
    private val enabled: Boolean,
    private val existingTypeByToken: Map<Token<PRODUCT_CUSTOMIZATION>, CustomizationType>,
) {
    fun recordAccepted(customization: CustomizationField) {
        if (enabled) CustomizationProductWriteValidationMetric.recordAccepted(customizationType(customization))
    }

    fun recordRejected(customization: CustomizationField, failureType: ProductValidationException.Type) {
        if (enabled) {
            CustomizationProductWriteValidationMetric.recordRejected(failureType, customizationType(customization))
        }
    }

    fun recordProductRejected(failureType: ProductValidationException.Type) {
        if (enabled) CustomizationProductLevelValidationMetric.recordRejected(failureType)
    }

    fun recordRejected(customizations: List<CustomizationField>, failureType: ProductValidationException.Type) {
        for (customization in customizations) {
            recordRejected(customization, failureType)
        }
    }

    private fun customizationType(customization: CustomizationField): CustomizationType? =
        customization.type ?: customization.token?.toToken<PRODUCT_CUSTOMIZATION>()?.let { existingTypeByToken[it] }
}

private data class CustomizationField(
    val token: String?,
    val type: CustomizationType?,
    val active: Boolean?,
    val fieldName: String?,
    val instructions: String?,
    val retailerInputMaxChars: Long?,
    val allowedValues: List<ProductCustomizationAllowedValue>,
    val acceptedFileTypes: List<String>,
)

private fun ProductCustomization.toCustomizationField(): CustomizationField = CustomizationField(
    token = token,
    type = type,
    active = active,
    fieldName = fieldName,
    instructions = instructions,
    retailerInputMaxChars = retailerInputMaxChars,
    allowedValues = allowedValues,
    acceptedFileTypes = acceptedFileTypes,
)
