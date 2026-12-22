package com.faire.catalogs.bulk_products.validators.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImportDraftIssueNotes
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.MinOrderQuantityType
import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.catalogs.bulk_products.service.SellingMethod
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMoqConstraintEvaluator.BY_THE_ITEM_CASE_SIZE_NOT_ONE_ERROR_KEY
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMoqConstraintEvaluator.Flavor
import com.faire.catalogs.bulk_products.validators.service.CaseSizeAndMoqConstraintEvaluator.SellingMode
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.localization.StringTranslator
import com.faire.product.ProductVariationOptionNamesProvider
import com.faire.proto.data.BulkProductImportRun
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CaseSizeAndMOQProductValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val productVariationOptionNamesProvider: ProductVariationOptionNamesProvider,
    private val settings: Settings,
) : ProductOrOptionDataValidator {
    override val applicableImportTypes = setOf(
        BulkProductImportRun.ImportType.VALIDATION_ONLY,
        BulkProductImportRun.ImportType.BULK_UPLOADER,
    )

    override fun validate(productOrOptionDataRow: ProductOrOptionDataRow, logger: ImportLogger): Boolean = true

    override fun validateChunk(
        brandToken: Token<BRAND>,
        importType: BulkProductImportRun.ImportType,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        logger: ImportLogger,
    ): Boolean {
        val productOrOptionData = productOrOptionDataRows.first().productOrOptionData
        val flavor = if (productOrOptionData.noSellingMethod()) Flavor.MOQ_TYPE else Flavor.SELLING_METHOD
        val constraintErrorKey = CaseSizeAndMoqConstraintEvaluator.errorKey(
            flavor = flavor,
            sellingMode = sellingMode(productOrOptionData, flavor),
            status = productOrOptionData.status,
            caseQuantity = productOrOptionData.caseQuantity,
            minOrderQuantity = productOrOptionData.minOrderQuantity,
            hasSizeVariation = CaseSizeAndMoqConstraintEvaluator.hasSizeVariation(
                option1Name = productOrOptionData.option1Name,
                option2Name = productOrOptionData.option2Name,
                option3Name = productOrOptionData.option3Name,
                productVariationOptionNames = productVariationOptionNamesProvider.get(),
            ),
        )

        val coreImprovementsEnabled = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
        val alreadyDraftByTheItemCaseSizeIssue = constraintErrorKey == null &&
            coreImprovementsEnabled &&
            productOrOptionData.existingProduct == null &&
            productOrOptionData.status != ProductOrOptionStatus.DELETED &&
            flavor == Flavor.SELLING_METHOD &&
            sellingMode(productOrOptionData, flavor) == SellingMode.BY_THE_ITEM &&
            productOrOptionData.caseQuantity?.let { it > 1 } == true

        val productOrOptionDataList = productOrOptionDataRows.map { it.productOrOptionData }
        val caseQuantity = productOrOptionData.caseQuantity
        if (alreadyDraftByTheItemCaseSizeIssue) {
            logger.logRowWarning(
                productOrOptionDataRows.first(),
                BulkImportDraftIssueNotes.caseSizeWarning(
                    stringTranslator,
                    listOf(productOrOptionData),
                    checkNotNull(caseQuantity),
                ),
            )
            return true
        }

        if (
            constraintErrorKey == BY_THE_ITEM_CASE_SIZE_NOT_ONE_ERROR_KEY &&
            productOrOptionData.status != ProductOrOptionStatus.DELETED &&
            coreImprovementsEnabled
        ) {
            val warning = if (productOrOptionData.existingProduct != null) {
                for (data in productOrOptionDataList) {
                    data.caseQuantity = null
                }
                BulkImportDraftIssueNotes.caseSizeKeptExistingWarning(stringTranslator, checkNotNull(caseQuantity))
            } else {
                for (data in productOrOptionDataList) {
                    if (data.status != ProductOrOptionStatus.DELETED) {
                        data.status = ProductOrOptionStatus.DRAFT
                    }
                }
                BulkImportDraftIssueNotes.caseSizeWarning(
                    stringTranslator,
                    productOrOptionDataList,
                    checkNotNull(caseQuantity),
                )
            }
            logger.logRowWarning(productOrOptionDataRows.first(), warning)
            return true
        }

        if (constraintErrorKey == null) {
            return true
        }

        logger.logRowErrors(productOrOptionDataRows, stringTranslator.getError(constraintErrorKey))
        return false
    }

    private fun sellingMode(
        productOrOptionData: ProductOrOptionData,
        flavor: Flavor,
    ): SellingMode? {
        return if (flavor == Flavor.MOQ_TYPE) {
            when (productOrOptionData.minOrderQuantityType) {
                MinOrderQuantityType.OPEN_PACK -> SellingMode.OPEN_SIZING
                MinOrderQuantityType.CASE_PACK -> SellingMode.BY_THE_CASE
                null -> null
            }
        } else {
            when (productOrOptionData.getSellingMethod()) {
                SellingMethod.OPEN_SIZING -> SellingMode.OPEN_SIZING
                SellingMethod.BY_THE_CASE -> SellingMode.BY_THE_CASE
                SellingMethod.BY_THE_ITEM -> SellingMode.BY_THE_ITEM
                null -> null
            }
        }
    }
}
