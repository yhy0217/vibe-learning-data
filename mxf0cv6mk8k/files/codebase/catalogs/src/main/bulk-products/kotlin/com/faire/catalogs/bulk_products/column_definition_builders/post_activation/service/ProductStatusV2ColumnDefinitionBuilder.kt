package com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.catalogs.bulk_products.column_definition_builders.post_activation.service.PostActivationLinesheetStyleProperties.PRODUCT_INFO_GROUP_COLUMN_COLOR
import com.faire.catalogs.bulk_products.column_definition_builders.service.UnfilteredColumnDefinitionBuilder
import com.faire.catalogs.bulk_products.service.ColumnDefinitionSheetValues
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusConverter
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusTranslationProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.xlsx.columns.ColumnDefinition
import com.faire.xlsx.columns.ColumnIdentifier
import com.faire.xlsx.columns.EditableConstrainedStringValueColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductStatusV2ColumnDefinitionBuilder @Inject constructor(
    private val productOrOptionStatusTranslationProvider: ProductOrOptionStatusTranslationProvider,
    private val productOrOptionStatusesConverter: ProductOrOptionStatusConverter,
) : UnfilteredColumnDefinitionBuilder<ProductOrOptionData>() {
    override fun buildColumnDefinition(
        identifier: ColumnIdentifier,
        columnIndex: Int,
    ): ColumnDefinition<ProductOrOptionData> {
        val lifecycleStateStrings = productOrOptionStatusTranslationProvider.get()
        return EditableConstrainedStringValueColumn(
            columnIndex = columnIndex,
            displayName = stringTranslator.get("xlsx_bulk_uploader.product_status_header"),
            identifier = ProductColumnIdentifier.STATUS_V2,
            width = 20,
            overrideMandatoryOptionalTextColor = null,
            overrideHeaderColor = PRODUCT_INFO_GROUP_COLUMN_COLOR,
            values = getLocalizedProductStatusValues(),
            writeFunction = { productOrOptionData ->
                productOrOptionData.status?.let { productOrOptionStatusesConverter.toLifecycleStateString(it) }
            },
            decorator = { parsedStatus ->
                val parsed = productOrOptionStatusesConverter.fromLifecycleStateString(parsedStatus)
                status = parsed
                sheetStatus = parsed
            },
            legacyValuesMapping = mapOf(
                "Inedito" to lifecycleStateStrings.unpublishedStatusString,
                "ordinato su prenotazione" to lifecycleStateStrings.backorderedStatusString,
                "Rupture de stock" to lifecycleStateStrings.outOfStockStatusString,
            ),
            stringTranslator = stringTranslator,
        )
    }

    override fun buildColumnDefinitionSheetValues(
        brandToken: Token<BRAND>,
        identifier: ColumnIdentifier,
    ): ColumnDefinitionSheetValues {
        val productOrOptionStatuses = productOrOptionStatusTranslationProvider.get()
        return ColumnDefinitionSheetValues(
            descriptionText = stringTranslator.get(
                "xlsx_bulk_uploader.status_2_description",
                productOrOptionStatuses.draftStatusString,
                productOrOptionStatuses.publishedStatusString,
                productOrOptionStatuses.unpublishedStatusString,
                productOrOptionStatuses.deletedStatusString,
            ),
            validValuesText = bulkUploaderLocalizedStrings.getSeeDataOptionsSheetMessage(),
            mandatoryOrOptionalText = stringTranslator.get(
                "xlsx_bulk_uploader.optional_published_default_subheader",
                productOrOptionStatuses.publishedStatusString,
            ),
            canDifferAcrossOptionsText = stringTranslator.get("xlsx_bulk_uploader.values_must_be_same"),
        )
    }

    private fun getLocalizedProductStatusValues(): List<String> {
        val productOrOptionStatuses = productOrOptionStatusTranslationProvider.get()

        return listOf(
            productOrOptionStatuses.publishedStatusString,
            productOrOptionStatuses.unpublishedStatusString,
            productOrOptionStatuses.deletedStatusString,
            productOrOptionStatuses.draftStatusString,
        )
    }
}
