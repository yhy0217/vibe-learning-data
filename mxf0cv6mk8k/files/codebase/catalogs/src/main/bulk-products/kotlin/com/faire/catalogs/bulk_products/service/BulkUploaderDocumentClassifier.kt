package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.mapper.service.LinesheetMapperService
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductClassifyDocumentsResponse.DocumentClassification
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.BulkProductImportRun.LinesheetConfigType
import com.faire.proto.data.BulkUploadDocumentClassification
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

@Singleton
internal class BulkUploaderDocumentClassifier @Inject constructor(
    private val transactor: Transactor,
    private val linesheetMapperService: LinesheetMapperService,
    private val documentSheetLoader: DocumentSheetLoader,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
) {
    fun classifyDocuments(
        brandToken: Token<BRAND>,
        localeKey: LocaleKey,
        documentTokens: List<Token<DOCUMENT>>,
    ): List<DocumentClassification> {
        val classifications = mutableListOf<DocumentClassification>()
        for (documentToken in documentTokens) {
            val result = documentSheetLoader.load(
                documentToken = documentToken,
                localeKey = localeKey,
                importType = BulkProductImportRun.ImportType.BULK_UPLOADER,
                readStoredResultWhenFormulaFails = llmBulkUploadAndActionsExperiment.isEnabled(brandToken),
            )

            when (result) {
                is LoadedProductSheet.Success -> classifications.addFaireTemplate(documentToken)
                is LoadedProductSheet.ReadFailure -> classifications.addUserTemplate(documentToken)
                is LoadedProductSheet.NotAFaireTemplate -> {
                    logger.info(
                        "Document is not a Faire template",
                        mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) + CustomLogDetails.metadata(
                            "documentToken" to documentToken.id,
                            "reason" to result.reason.name,
                            "validationErrorMessage" to result.validationErrorMessage.orEmpty(),
                        ),
                    )
                    classifyUserTemplate(
                        brandToken = brandToken,
                        localeKey = localeKey,
                        documentToken = documentToken,
                        errorMessage = result.localizedErrorMessage,
                        classifications = classifications,
                    )
                }
                is LoadedProductSheet.MissingDocument -> classifications.addError(documentToken)
            }
        }

        return classifications
    }

    private fun classifyUserTemplate(
        brandToken: Token<BRAND>,
        localeKey: LocaleKey,
        documentToken: Token<DOCUMENT>,
        errorMessage: String?,
        classifications: MutableList<DocumentClassification>,
    ) {
        val brandShopCurrency = transactor.callReplicaReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).shopCurrency
        }

        val matchResult = linesheetMapperService.matchConfig(
            locale = localeKey,
            documentToken = documentToken,
            brandShopCurrency = brandShopCurrency,
            brandToken = brandToken,
        )

        if (matchResult == null) {
            classifications.addUserTemplate(documentToken, errorMessage)
            return
        }

        classifications.add(
            DocumentClassification(
                documentToken = documentToken.id,
                classification = matchResult.first.toDocumentClassification(),
                errorMessage = errorMessage,
            ),
        )
    }
}

private fun MutableList<DocumentClassification>.addError(documentToken: Token<DOCUMENT>) {
    add(
        DocumentClassification(
            documentToken = documentToken.id,
            classification = BulkUploadDocumentClassification.ERROR,
        ),
    )
}

private fun MutableList<DocumentClassification>.addUserTemplate(
    documentToken: Token<DOCUMENT>,
    errorMessage: String? = null,
) {
    add(
        DocumentClassification(
            documentToken = documentToken.id,
            classification = BulkUploadDocumentClassification.USER_TEMPLATE,
            errorMessage = errorMessage,
        ),
    )
}

private fun MutableList<DocumentClassification>.addFaireTemplate(documentToken: Token<DOCUMENT>) {
    add(
        DocumentClassification(
            documentToken = documentToken.id,
            classification = BulkUploadDocumentClassification.FAIRE_TEMPLATE,
        ),
    )
}

private fun LinesheetConfigType.toDocumentClassification(): BulkUploadDocumentClassification {
    return when (this) {
        LinesheetConfigType.ETSY_LINESHEET -> BulkUploadDocumentClassification.ETSY_TEMPLATE
        LinesheetConfigType.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_LINESHEET ->
            BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
        LinesheetConfigType.FAIRE_LINESHEET -> BulkUploadDocumentClassification.FAIRE_TEMPLATE
        LinesheetConfigType.SHOPIFY_LINESHEET ->
            BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
        LinesheetConfigType.WOO_COMMERCE_LINESHEET -> BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE
        LinesheetConfigType.N41_LINESHEET -> BulkUploadDocumentClassification.N41_TEMPLATE
        LinesheetConfigType.LINESHEET_CONFIG_TYPE_UNKNOWN,
        -> BulkUploadDocumentClassification.BULK_UPLOAD_DOCUMENT_CLASSIFICATION_UNKNOWN
    }
}
