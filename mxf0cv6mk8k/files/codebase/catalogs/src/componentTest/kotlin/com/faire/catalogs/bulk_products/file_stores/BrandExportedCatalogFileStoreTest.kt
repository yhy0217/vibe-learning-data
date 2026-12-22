package com.faire.catalogs.bulk_products.file_stores

import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.common.toInputStream
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.persistence.FakeMysqlModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandExportedCatalogFileStoreTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(TestAmazonS3Module, FakeMysqlModule)
        .build()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var brandExportedCatalogFileStore: BrandExportedCatalogFileStore

    @Test
    fun `document id`() {
        clock.setNow(DateTime(2020, 1, 1, 0, 0))
        repeat(2) { idx ->
            val documentId = brandExportedCatalogFileStore.getDocumentId(
                batch_operation_token = "bat_faketoken".toToken(),
                chunkNumber = idx,
            )
            assertThat(documentId).isEqualTo("2020/01/01/bat_faketoken/$idx")
        }
    }

    @Test
    fun `collection bulk add error file document id`() {
        val documentId = brandExportedCatalogFileStore.getCollectionBulkAddErrorFileDocumentId(
            brandToken = "b_faketoken".toToken(),
            errorFileId = "error-file-id",
        )

        assertThat(documentId).isEqualTo("collection-bulk-add-errors/b_faketoken/error-file-id")
    }

    @Test
    fun `bucket name`() {
        assertThat(brandExportedCatalogFileStore.getBucketName()).isEqualTo("faire-us-east-1-test-catalogs-bulkproductexports")
        assertThat(brandExportedCatalogFileStore.getLegacyBucketName()).isEqualTo("faire-us-east-1-test-bulkproductexports")
    }

    @Test
    fun `save and get signed url`() {
        clock.setNow(DateTime(2020, 1, 1, 0, 0))
        val file = "test"

        // Save file
        val documentId = brandExportedCatalogFileStore.getDocumentId(
            batch_operation_token = "bat_faketoken".toToken(),
            chunkNumber = 0,
        )
        brandExportedCatalogFileStore.saveToS3(documentId, file.toInputStream())

        // Check file is saved to s3
        s3Client.getInputStream(
            bucketName = "faire-us-east-1-test-catalogs-bulkproductexports",
            fileName = "2020/01/01/bat_faketoken/0",
        )!!.use { assertThat(it.readAllBytes()).isEqualTo(file.toByteArray()) }

        // Check we can get a signed url for file
        val signedUrl = brandExportedCatalogFileStore.getSignedDocumentUrl(
            documentId = "2020/01/01/bat_faketoken/0",
            downloadedFileName = "faire-products0.xlsx",
        )
        assertThat(signedUrl).isNotNull()
    }
}
