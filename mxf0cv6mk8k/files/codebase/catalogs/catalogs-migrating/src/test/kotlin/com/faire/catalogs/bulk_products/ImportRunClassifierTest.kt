package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.common.Token
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BulkProductImportRun.ImportStatus
import com.faire.proto.data.BulkProductImportRun.ImportStatus.COMPLETE
import com.faire.proto.data.BulkProductImportRun.ImportStatus.IN_PROGRESS
import com.faire.proto.data.BulkProductImportRun.ImportStatus.MAPPING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.PENDING
import com.faire.proto.data.BulkProductImportRun.ImportStatus.SUBMITTED
import com.faire.proto.data.BulkUploadDocumentClassification
import com.faire.proto.data.BulkUploadDocumentClassification.BULK_UPLOAD_DOCUMENT_CLASSIFICATION_UNKNOWN
import com.faire.proto.data.BulkUploadDocumentClassification.ERROR
import com.faire.proto.data.BulkUploadDocumentClassification.ETSY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.FAIRE_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.N41_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.SHOPIFY_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.USER_TEMPLATE
import com.faire.proto.data.BulkUploadDocumentClassification.WOO_COMMERCE_TEMPLATE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val EXPECTED_RECEIVES_PHOTOS_BEFORE_RUN_BY_CLASSIFICATION = mapOf(
    BULK_UPLOAD_DOCUMENT_CLASSIFICATION_UNKNOWN to false,
    FAIRE_TEMPLATE to false,
    USER_TEMPLATE to false,
    ERROR to false,
    ETSY_TEMPLATE to true,
    WOO_COMMERCE_TEMPLATE to true,
    FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE to false,
    SHOPIFY_TEMPLATE to true,
    N41_TEMPLATE to true,
)

private val EXPECTED_LEFT_FOR_ANOTHER_MAPPER_DELIVERY = mapOf(
    PENDING to false,
    MAPPING to false,
    SUBMITTED to true,
    IN_PROGRESS to true,
    COMPLETE to true,
)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImportRunClassifierTest {

    @Test
    fun `expectations should cover every classification`() {
        assertThat(EXPECTED_RECEIVES_PHOTOS_BEFORE_RUN_BY_CLASSIFICATION.keys)
            .containsExactlyInAnyOrderElementsOf(BulkUploadDocumentClassification.entries)
    }

    @ParameterizedTest
    @EnumSource(BulkUploadDocumentClassification::class)
    fun `receivesPhotosBeforeRun should match the expected value for each classification`(
        classification: BulkUploadDocumentClassification,
    ) {
        assertThat(ImportRunClassifier.receivesPhotosBeforeRun(classification))
            .isEqualTo(EXPECTED_RECEIVES_PHOTOS_BEFORE_RUN_BY_CLASSIFICATION.getValue(classification))
    }

    @Test
    fun `photoUploadFolders should keep only platform documents in request order`() {
        val faireTemplate = Token.generate<DOCUMENT>()
        val n41 = Token.generate<DOCUMENT>()
        val legacyMultiImage = Token.generate<DOCUMENT>()
        val etsy = Token.generate<DOCUMENT>()
        val wooCommerce = Token.generate<DOCUMENT>()

        val folders = ImportRunClassifier.photoUploadFolders(
            requestDocumentTokens = listOf(faireTemplate, n41, legacyMultiImage, etsy, wooCommerce),
            classificationMap = mapOf(
                WOO_COMMERCE_TEMPLATE to setOf(wooCommerce),
                ETSY_TEMPLATE to setOf(etsy),
                FAIRE_LEGACY_MULTI_IMAGE_COLUMN_TEMPLATE to setOf(legacyMultiImage),
                N41_TEMPLATE to setOf(n41),
            ),
        )

        assertThat(folders).containsExactly(n41, etsy, wooCommerce)
    }

    @Test
    fun `photoUploadFolders should keep the first platform document after more Faire templates than the cap`() {
        val faireTemplates = List(PhotoUploads.MAX_FOLDERS_PER_RUN + 2) { Token.generate<DOCUMENT>() }
        val shopify = Token.generate<DOCUMENT>()

        val folders = ImportRunClassifier.photoUploadFolders(
            requestDocumentTokens = faireTemplates + shopify,
            classificationMap = mapOf(SHOPIFY_TEMPLATE to setOf(shopify)),
        )

        assertThat(folders).containsExactly(shopify)
    }

    @Test
    fun `photoUploadFolders should keep the first platform documents up to the cap`() {
        val shopifyDocuments = List(PhotoUploads.MAX_FOLDERS_PER_RUN + 1) { Token.generate<DOCUMENT>() }

        val folders = ImportRunClassifier.photoUploadFolders(
            requestDocumentTokens = shopifyDocuments,
            classificationMap = mapOf(SHOPIFY_TEMPLATE to shopifyDocuments.toSet()),
        )

        assertThat(folders).containsExactlyElementsOf(shopifyDocuments.take(PhotoUploads.MAX_FOLDERS_PER_RUN))
    }

    @Test
    fun `expectations should cover every status`() {
        assertThat(EXPECTED_LEFT_FOR_ANOTHER_MAPPER_DELIVERY.keys)
            .containsExactlyInAnyOrderElementsOf(ImportStatus.entries)
    }

    @ParameterizedTest
    @EnumSource(ImportStatus::class)
    fun `isLeftForAnotherMapperDelivery should match the expected value for each status`(status: ImportStatus) {
        assertThat(ImportRunClassifier.isLeftForAnotherMapperDelivery(status))
            .isEqualTo(EXPECTED_LEFT_FOR_ANOTHER_MAPPER_DELIVERY.getValue(status))
    }
}
