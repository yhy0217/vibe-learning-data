package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkProductBrandCurrencyCalculator
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.FaireMoney
import com.faire.xlsx.columns.EditablePriceColumn
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class MandatoryColumnsForVbsValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val bulkProductBrandCurrencyCalculator: BulkProductBrandCurrencyCalculator,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(VALIDATION_ONLY)

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean {
        val productOrOptionData = productOrOptionDataRow.productOrOptionData
        val missingFields = listOfNotNull(
            validateFieldProvided(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.description_header"),
            ) { it.description },
            validateFieldProvided(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.product_name_header"),
            ) { it.name },
        ) + getMandatoryPriceColumns(productOrOptionData) +
            getMandatorySellingMethodRedesignColumns(productOrOptionData)

        val hasMissingFields = missingFields.isNotEmpty()
        if (hasMissingFields) {
            logger.logRowError(
                productOrOptionDataRow,
                stringTranslator.getError(
                    "xlsx_bulk_uploader.error.missing_required_field",
                    missingFields.joinToString(","),
                ),
            )
        }

        return !hasMissingFields
    }

    private fun getMandatoryPriceColumns(productOrOptionData: ProductOrOptionData): List<String> {
        if (productOrOptionData.status == ProductOrOptionStatus.DRAFT) return listOf()

        return when (bulkProductBrandCurrencyCalculator.get()) {
            CurrencyUnit.CAD ->
                listOfNotNull(
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                            CurrencyUnit.CAD.code,
                        ),
                    ) { it.canadianWholesalePrice },
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                            CurrencyUnit.CAD.code,
                        ),
                    ) { it.canadianRetailPrice },
                )
            CurrencyUnit.EUR ->
                listOfNotNull(
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                            CurrencyUnit.EUR.code,
                        ),
                    ) { it.euWholesalePrice },
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                            CurrencyUnit.EUR.code,
                        ),
                    ) { it.euRetailPrice },
                )
            CurrencyUnit.GBP ->
                listOfNotNull(
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                            CurrencyUnit.GBP.code,
                        ),
                    ) { it.ukWholesalePrice },
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                            CurrencyUnit.GBP.code,
                        ),
                    ) { it.ukRetailPrice },
                )
            else -> {
                listOfNotNull(
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.wholesale_price",
                            CurrencyUnit.USD.code,
                        ),
                    ) { it.wholesalePrice },
                    validateFieldProvided(
                        productOrOptionData,
                        stringTranslator.get(
                            "xlsx_bulk_uploader.vbs_v2.headers.display_name.retail_price",
                            CurrencyUnit.USD.code,
                        ),
                    ) { it.retailPrice },
                )
            }
        }
    }

    private fun getMandatorySellingMethodRedesignColumns(productOrOptionData: ProductOrOptionData): List<String> {
        if (productOrOptionData.noSellingMethod()) return listOf()

        return listOfNotNull(
            validateFieldProvided(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.selling_method_header"),
            ) { it.getSellingMethod() },
            validateFieldProvided(
                productOrOptionData,
                stringTranslator.get("xlsx_bulk_uploader.min_order_quantity_header"),
            ) { it.minOrderQuantity },
        )
    }

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean = true

    private fun validateFieldProvided(
        productOrOptionData: ProductOrOptionData,
        columnName: String,
        fieldExtractor: (ProductOrOptionData) -> Any?,
    ): String? {
        val fieldValue = fieldExtractor(productOrOptionData)
        return if (fieldValue == null ||
            (fieldValue is String && fieldValue.isBlank()) ||
            (fieldValue is FaireMoney && fieldValue == EditablePriceColumn.BLANK)
        ) {
            columnName
        } else {
            null
        }
    }
}
