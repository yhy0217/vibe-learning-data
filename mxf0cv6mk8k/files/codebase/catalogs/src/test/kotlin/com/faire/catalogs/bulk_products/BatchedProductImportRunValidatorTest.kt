package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.catalogs.bulk_products.service.BatchedProductImportRunValidator
import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BatchedProductImportRunRequest.ClassificationToDocumentTokens
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BatchedProductImportRunValidatorTest {

    private val doc1 = Token.generate<DOCUMENT>()
    private val doc2 = Token.generate<DOCUMENT>()
    private val documentNames: Map<Token<DOCUMENT>, String> = mapOf(
        doc1 to "etsy-1.xlsx",
        doc2 to "etsy-2.xlsx",
    )
    private val enabled = setOf(ETSY_TEMPLATE, FAIRE_TEMPLATE, FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE)

    @Test
    fun `empty documentTokens list throws bad-request`() {
        val classifications = listOf(
            ClassificationToDocumentTokens(classification = ETSY_TEMPLATE, documentTokens = listOf()),
        )

        assertThatThrownBy {
            BatchedProductImportRunValidator.parseAndValidate(
                classificationToDocumentTokens = classifications,
                documentNames = documentNames,
                enabledTemplates = enabled,
            )
        }.isBadRequest("Classification must have at least one document")
    }

    @Test
    fun `disabled template classification throws bad-request`() {
        val classifications = listOf(
            ClassificationToDocumentTokens(classification = SHOPIFY_TEMPLATE, documentTokens = listOf(doc1.id)),
        )

        assertThatThrownBy {
            BatchedProductImportRunValidator.parseAndValidate(
                classificationToDocumentTokens = classifications,
                documentNames = documentNames,
                enabledTemplates = enabled,
            )
        }.isBadRequest("Classification must be a valid classification")
    }

    @Test
    fun `unknown documentToken throws bad-request`() {
        val unknown = Token.generate<DOCUMENT>()
        val classifications = listOf(
            ClassificationToDocumentTokens(classification = ETSY_TEMPLATE, documentTokens = listOf(unknown.id)),
        )

        assertThatThrownBy {
            BatchedProductImportRunValidator.parseAndValidate(
                classificationToDocumentTokens = classifications,
                documentNames = documentNames,
                enabledTemplates = enabled,
            )
        }.isBadRequest("Document not found in the list of documents")
    }

    @Test
    fun `valid classifications group documentTokens by classification`() {
        val classifications = listOf(
            ClassificationToDocumentTokens(
                classification = ETSY_TEMPLATE,
                documentTokens = listOf(doc1.id),
            ),
            ClassificationToDocumentTokens(
                classification = FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE,
                documentTokens = listOf(doc2.id),
            ),
        )

        val result = BatchedProductImportRunValidator.parseAndValidate(
            classificationToDocumentTokens = classifications,
            documentNames = documentNames,
            enabledTemplates = enabled,
        )

        assertThat(result).containsOnlyKeys(ETSY_TEMPLATE, FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE)
        assertThat(result[ETSY_TEMPLATE]).containsExactly(doc1)
        assertThat(result[FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE]).containsExactly(doc2)
    }
}
