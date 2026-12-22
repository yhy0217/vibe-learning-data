package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.errors.service.getWarning
import com.faire.catalogs.bulk_products.service.ColumnSetGeneratorProvider
import com.faire.catalogs.bulk_products.service.CustomizationColumnLabels
import com.faire.catalogs.bulk_products.service.CustomizationGroupData
import com.faire.catalogs.bulk_products.service.CustomizationGroupField
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.CHAR_LIMIT
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.NAME
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.OPTIONS
import com.faire.catalogs.bulk_products.service.CustomizationGroupField.TYPE
import com.faire.catalogs.bulk_products.service.FulfilledByFaireOutOfStockPreferencesResolver
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.CurrencyUnitConstants
import com.faire.localization.StringTranslator
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun.ImportType
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class DataConsistencyValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    private val columnSetGeneratorProvider: ColumnSetGeneratorProvider,
    private val settings: Settings,
    private val customizationColumnLabels: CustomizationColumnLabels,
    private val fulfilledByFaireOutOfStockPreferencesResolver: FulfilledByFaireOutOfStockPreferencesResolver,
) : ProductOrOptionDataValidator {
    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean = true

    override val applicableImportTypes = setOf(VALIDATION_ONLY, BULK_UPLOADER)

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean {
        val rows = productOrOptionDataRows.map { it.productOrOptionData }

        val inconsistentDescription = validateFieldSameAcrossAllRows(
            rows,
            stringTranslator.get("xlsx_bulk_uploader.description_header"),
        ) { it.description }
        val unifiesDescription = inconsistentDescription != null &&
            settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)

        if (unifiesDescription && rows.any { it.getVariations().isEmpty() }) {
            logger.logRowErrors(
                productOrOptionDataRows,
                stringTranslator.getError("xlsx_bulk_uploader.error.product_name_used_twice"),
            )
            return false
        }

        val inconsistentAttributeFields = validateAttributeFieldsConsistentAcrossAllRows(importType, rows)

        val inconsistentFieldNames = listOfNotNull(
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.product_status_header"),
            ) { it.status },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.product_type_header"),
            ) { it.productType },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.product_type_header"),
            ) { it.cleanProductType },
            validateFieldSameAcrossAllRows(
                rows,
                "Target Customer",
            ) { it.targetCustomer },
            inconsistentDescription.takeUnless { unifiesDescription },
            validateOptionNameFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.option_1_name_header"),
            ) { it.option1Name },
            validateOptionNameFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.option_2_name_header"),
            ) { it.option2Name },
            validateOptionNameFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.option_3_name_header"),
            ) { it.option3Name },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.case_quantity_header"),
            ) { it.caseQuantity },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
            ) { it.minOrderQuantity },
            validateSellingMethodSameAcrossRows(rows),
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.fabric_content_header"),
            ) { it.fabricContent },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.ingredients_header"),
            ) { it.ingredients },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.made_in_country_header"),
            ) { it.madeInCountry },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.tester_price_header"),
            ) { it.testerPrice },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.customizable_header"),
            ) { it.hasCustomization },
            validateFieldSameAcrossAllRows(
                rows,
                customizationChargeHeader(CurrencyUnit.USD),
            ) { it.customizationCharge },
            validateFieldSameAcrossAllRows(
                rows,
                customizationChargeHeader(CurrencyUnit.CAD),
            ) { it.canadianCustomizationCharge },
            validateFieldSameAcrossAllRows(
                rows,
                customizationChargeHeader(CurrencyUnit.GBP),
            ) { it.ukCustomizationCharge },
            validateFieldSameAcrossAllRows(
                rows,
                customizationChargeHeader(CurrencyUnit.EUR),
            ) { it.euCustomizationCharge },
            validateFieldSameAcrossAllRows(
                rows,
                customizationChargeHeader(CurrencyUnit.AUD),
            ) { it.australianCustomizationCharge },
            validateFieldSameAcrossAllRows(
                rows,
                customizationChargeHeader(CurrencyUnitConstants.MXN),
            ) { it.mexicanCustomizationCharge },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.customization_input_required_header"),
            ) { it.customizationInputRequired },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.customization_input_limit_header"),
            ) { it.customizationInputLimit },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.customization_instructions_header"),
            ) { it.customizationInstructions },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.customization_moq_header"),
            ) { it.customizationMOQ },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.custom_lead_time_header"),
            ) { it.customLeadTimeRange },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.best_seller_header"),
            ) { it.bestSeller },
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get(
                    if (fulfilledByFaireOutOfStockPreferencesResolver.isFulfilledByFaireBrand(brandToken)) {
                        "xlsx_bulk_uploader.continue_selling_header_fulfilled_by_faire"
                    } else {
                        "xlsx_bulk_uploader.continue_selling_header"
                    },
                ),
            ) { it.continueSellingWhenOutOfStock },
        ) + validateCustomizationGroupsConsistentAcrossAllRows(rows)

        val allInconsistentFieldNames = inconsistentFieldNames + inconsistentAttributeFields

        if (allInconsistentFieldNames.isNotEmpty()) {
            logger.logRowErrors(
                productOrOptionDataRows,
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.inconsistent_product_fields",
                    stringTranslator.concatenateListWithAnd(allInconsistentFieldNames),
                ),
            )
            return false
        }

        if (unifiesDescription) {
            useFirstRowDescription(productOrOptionDataRows, logger)
        }
        return true
    }

    private fun useFirstRowDescription(productOrOptionDataRows: List<ProductOrOptionDataRow>, logger: ImportLogger) {
        val description = productOrOptionDataRows.first().productOrOptionData.description
        val note = stringTranslator.getWarning("xlsx_bulk_uploader.warning.description_unified")
            .copy(columnIdentifier = PRODUCT_DESCRIPTION.name)
        for (row in productOrOptionDataRows) {
            if (row.productOrOptionData.description != description) {
                row.productOrOptionData.description = description
                logger.logRowWarning(row, note)
            }
        }
    }

    private fun validateAttributeFieldsConsistentAcrossAllRows(
        importType: ImportType,
        rows: List<ProductOrOptionData>,
    ): List<String> {
        val inconsistentAttributeIdentifiers = rows.flatMapTo(mutableSetOf()) { it.attributes.keys }
            .filter { columnIdentifier -> rows.distinctBy { it.attributes[columnIdentifier] }.size > 1 }

        val columnSetGenerator = columnSetGeneratorProvider.get(importType)
        return inconsistentAttributeIdentifiers.mapNotNull { columnIdentifier ->
            val displayName = columnSetGenerator.getColumnDefinitionForColumnIdentifier(
                identifier = columnIdentifier,
                columnIndex = -1,
                exportColumnFilters = null,
            )?.displayName

            if (displayName == null) {
                logger.warn(
                    "Attribute differs across rows but has no column definition, skipping validation",
                    CustomLogDetails.metadata("columnIdentifier" to columnIdentifier.value),
                )
            }
            displayName
        }
    }

    private fun validateCustomizationGroupsConsistentAcrossAllRows(rows: List<ProductOrOptionData>): List<String> {
        return (0 until ProductColumnIdentifier.CUSTOMIZATION_GROUP_COUNT).flatMap { groupIndex ->
            CustomizationGroupField.entries.mapNotNull { field ->
                validateFieldSameAcrossAllRows(rows, customizationColumnLabels.header(groupIndex, field)) {
                    it.customizationGroups[groupIndex].valueOf(field)
                }
            }
        }
    }

    private fun customizationChargeHeader(currency: CurrencyUnit): String = if (currency == CurrencyUnit.USD) {
        stringTranslator.get("xlsx_bulk_uploader.customization_charge_header")
    } else {
        stringTranslator.get("xlsx_bulk_uploader.customization_charge_header_currency", currency.code)
    }

    private fun validateOptionNameFieldSameAcrossAllRows(
        rows: List<ProductOrOptionData>,
        columnName: String,
        fieldExtractor: (ProductOrOptionData) -> Any?,
    ): String? {
        val productVariationOptionNames = productVariationOptionNamesProvider.get()
        val optionNameValues = rows.mapNotNull { (fieldExtractor(it) as String?)?.lowercase() }
        // For the "Option # Name" fields, we allow mixing name values with the same name suffixed with "|Multiple"
        // for a "compact" multi-value syntax.
        if (optionNameValues.map { name ->
                productVariationOptionNames.removeMultipleOptionNameSuffix(name)
            }.distinct().size == 1
        ) {
            return null
        }

        if (optionNameValues.all { productVariationOptionNames.isSizeOptionNameValid(it) }) {
            return null
        }

        return validateFieldSameAcrossAllRows(rows, columnName, fieldExtractor)
    }

    private fun validateFieldSameAcrossAllRows(
        rows: List<ProductOrOptionData>,
        columnName: String,
        fieldExtractor: (ProductOrOptionData) -> Any?,
    ): String? {
        return if (rows.distinctBy { fieldExtractor(it) }.size > 1) {
            columnName
        } else {
            null
        }
    }

    private fun validateSellingMethodSameAcrossRows(rows: List<ProductOrOptionData>): String? {
        return if (rows.first().noSellingMethod()) {
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.moq_type_header"),
            ) { it.minOrderQuantityType }
        } else {
            validateFieldSameAcrossAllRows(
                rows,
                stringTranslator.get("xlsx_bulk_uploader.selling_method_header"),
            ) { it.getSellingMethod() }
        }
    }
}

private fun CustomizationGroupData.valueOf(field: CustomizationGroupField): Any? = when (field) {
    NAME -> name
    TYPE -> type
    OPTIONS -> options
    CHAR_LIMIT -> charLimit
}
