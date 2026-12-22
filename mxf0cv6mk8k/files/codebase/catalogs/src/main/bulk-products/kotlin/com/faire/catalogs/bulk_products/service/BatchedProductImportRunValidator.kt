package com.faire.catalogs.bulk_products.service

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.toToken
import com.faire.proto.data.BatchedProductImportRunRequest
import com.faire.proto.data.BulkUploadDocumentClassification

internal object BatchedProductImportRunValidator {
    fun parseAndValidate(
        classificationToDocumentTokens: List<BatchedProductImportRunRequest.ClassificationToDocumentTokens>,
        documentNames: Map<Token<DOCUMENT>, String>,
        enabledTemplates: Set<BulkUploadDocumentClassification>,
    ): Map<BulkUploadDocumentClassification, Set<Token<DOCUMENT>>> {
        requireRequest(classificationToDocumentTokens.all { it.documentTokens.isNotEmpty() }) {
            "Classification must have at least one document"
        }
        requireRequest(
            classificationToDocumentTokens.all {
                it.classification != null && it.classification!! in enabledTemplates
            },
        ) { "Classification must be a valid classification" }

        val parsed = classificationToDocumentTokens.groupBy { it.classification!! }
            .mapValues { (_, classifications) ->
                classifications.flatMap { classification ->
                    classification.documentTokens.map { it.toToken<DOCUMENT>() }
                }.toSet()
            }

        requireRequest(parsed.values.flatten().all { documentToken -> documentToken in documentNames.keys }) {
            "Document not found in the list of documents"
        }

        return parsed
    }
}
