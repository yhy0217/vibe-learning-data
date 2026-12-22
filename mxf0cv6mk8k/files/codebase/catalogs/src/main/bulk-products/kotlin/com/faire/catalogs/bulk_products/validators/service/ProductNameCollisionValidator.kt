package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.persistence.queries.BulkImportProductCatalogQueries
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.faire.proto.data.BulkProductImportRun.ImportType.VALIDATION_ONLY
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType.N41_LINESHEET
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * An N41 style's availability date can change its preorder flag between uploads of the same file.
 * A matching create token lets an already committed job finish even if the name is shared across preorder states.
 */
@Singleton
internal class ProductNameCollisionValidator @Inject constructor(
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(VALIDATION_ONLY, BULK_UPLOADER)

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean = true

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean {
        val firstRow = productOrOptionDataRows.first()
        val productOrOptionData = firstRow.productOrOptionData
        if (productOrOptionData.existingProduct != null) return true

        val productBrandToken = requireNotNull(productOrOptionData.brandToken)
        val name = requireNotNull(productOrOptionData.name)
        val isN41 = firstRow.linesheetType == N41_LINESHEET
        val preorder = if (isN41) null else productOrOptionData.preorderable ?: false
        val createToken = productOrOptionData.createIdempotenceToken
        val hasCollision = transactor.callPrimaryReadOnly { session ->
            if (preorder != null && createToken == null) {
                ProductQueries.productWithNameExistsForBrand(session, productBrandToken, name, preorder)
            } else {
                val matches = BulkImportProductCatalogQueries.findProductsWithName(
                    session,
                    productBrandToken,
                    name,
                    preorder,
                )
                when {
                    createToken == null -> matches.isNotEmpty()
                    isN41 -> matches.isNotEmpty() && matches.none { it.idempotenceToken == createToken }
                    else -> matches.any { it.idempotenceToken != createToken }
                }
            }
        }

        if (!hasCollision) return true

        logger.logRowErrors(
            productOrOptionDataRows,
            stringTranslator.getError("xlsx_bulk_uploader.error.product_name_exists"),
        )
        return false
    }
}
