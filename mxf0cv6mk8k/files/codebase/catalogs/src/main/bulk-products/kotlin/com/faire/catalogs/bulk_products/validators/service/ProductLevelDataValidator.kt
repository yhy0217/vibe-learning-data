package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductLevelDataValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    private val transactor: Transactor,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(VALIDATION_ONLY, BULK_UPLOADER)

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean = true

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean {
        val productOrOptionData = productOrOptionDataRows.first().productOrOptionData

        val existingProductToken = productOrOptionData.existingProduct?.token
        val isProductDeleted = if (existingProductToken != null) {
            transactor.callPrimaryReadOnly { session ->
                val dbProduct = ProductQueries.findByToken(
                    session,
                    existingProductToken,
                )

                dbProduct.states.lifecycleState == Product.LifecycleState.SOFT_DELETED
            }
        } else {
            false
        }

        if (isProductDeleted) {
            val productName = productOrOptionData.name!!
            logger.logRowErrors(
                productOrOptionDataRows,
                stringTranslator.getError("xlsx_bulk_uploader.error.deleted_product_edit", productName),
            )
            return false
        }

        if (productOrOptionData.shipByStartDate == null && productOrOptionData.shipByEndDate != null) {
            logger.logRowErrors(
                productOrOptionDataRows,
                stringTranslator.getError("xlsx_bulk_uploader.error.ship_end_date_without_ship_start_date"),
            )
            return false
        }

        if (productOrOptionData.shipByStartDate != null &&
            productOrOptionData.shipByEndDate != null &&
            productOrOptionData.shipByEndDate!!.isBefore(productOrOptionData.shipByStartDate)
        ) {
            logger.logRowErrors(
                productOrOptionDataRows,
                stringTranslator.getError("xlsx_bulk_uploader.error.expected_ship_date_end_is_before_start"),
            )
            return false
        }

        if (productOrOptionData.shipByStartDate != null &&
            productOrOptionData.orderByDate != null &&
            productOrOptionData.shipByStartDate!!.isBefore(productOrOptionData.orderByDate)
        ) {
            logger.logRowErrors(
                productOrOptionDataRows,
                stringTranslator.getError("xlsx_bulk_uploader.error.order_by_date_after_ship_start_date"),
            )
            return false
        }

        val productVariationOptionNames = productVariationOptionNamesProvider.get()
        val isPrePack = productOrOptionData.getPrePackSizeValue(productVariationOptionNames) != null
        if (isPrePack) {
            val errorKey = when (
                PrepackProductLevelChecks.check(
                    testerPrice = productOrOptionData.testerPrice,
                    hasCustomization = productOrOptionData.hasCustomization,
                )
            ) {
                PrepackProductLevelChecks.Error.TesterPriceOnPrepack -> "xlsx_bulk_uploader.error.prepacks_no_testers"
                PrepackProductLevelChecks.Error.CustomizationsOnPrepack -> "xlsx_bulk_uploader.error.prepacks_no_customizations"
                null -> null
            }
            if (errorKey != null) {
                logger.logRowErrors(productOrOptionDataRows, stringTranslator.getError(errorKey))
                return false
            }
        }

        return true
    }
}
