package com.faire.catalogs.bulk_products.file_stores

import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductsFileStore
import com.faire.common.toToken
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.persistence.FakeMysqlModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val BUCKET_NAME = "faire-us-east-1-test-catalogs-bulkimportruns"
private const val LEGACY_BUCKET_NAME = "faire-us-east-1-test-bulkimportruns"
private const val DOCUMENT_ID = "2020/01/01/bipr_fake/abcde"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductsFileStoreTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(TestAmazonS3Module, FakeMysqlModule)
        .build()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var brandBulkProductsFileStore: BrandBulkProductsFileStore

    @Test
    fun `document id`() {
        clock.setNow(DateTime(2020, 1, 1, 0, 0))
        assertThat(brandBulkProductsFileStore.getDocumentId("bipr_fake".toToken()))
            .startsWith("2020/01/01/bipr_fake/")
    }

    @Test
    fun `bucket names`() {
        assertThat(brandBulkProductsFileStore.getBucketName()).isEqualTo(BUCKET_NAME)
        assertThat(brandBulkProductsFileStore.getLegacyBucketName()).isEqualTo(LEGACY_BUCKET_NAME)
    }

    @Test
    fun `saveToS3 writes only to the new bucket`() {
        brandBulkProductsFileStore.saveToS3(DOCUMENT_ID, "new")

        assertThat(s3Client.exists(BUCKET_NAME, DOCUMENT_ID)).isTrue()
        assertThat(s3Client.exists(LEGACY_BUCKET_NAME, DOCUMENT_ID)).isFalse()
    }

    @Test
    fun `saveToS3 does not delete in the new bucket when nothing was deleted`() {
        amazonS3.throwOnDeleteObject(BUCKET_NAME, "legacy-deletions/$DOCUMENT_ID")

        brandBulkProductsFileStore.saveToS3(DOCUMENT_ID, "new")

        assertThat(readContents()).isEqualTo("new")
    }

    @Test
    fun `reads use the new bucket when the document is in both buckets`() {
        s3Client.put(bucketName = BUCKET_NAME, fileName = DOCUMENT_ID, content = "new")
        s3Client.put(bucketName = LEGACY_BUCKET_NAME, fileName = DOCUMENT_ID, content = "legacy contents")

        assertThat(readContents()).isEqualTo("new")
        assertThat(brandBulkProductsFileStore.getObjectSizeInS3(DOCUMENT_ID)).isEqualTo(3)
        assertThat(brandBulkProductsFileStore.checkExistsInS3(DOCUMENT_ID)).isTrue()
        assertThat(signedUrlBucket()).isEqualTo(BUCKET_NAME)
    }

    @Test
    fun `reads fall back to the legacy bucket when the document is missing from the new bucket`() {
        s3Client.put(bucketName = LEGACY_BUCKET_NAME, fileName = DOCUMENT_ID, content = "legacy contents")

        assertThat(readContents()).isEqualTo("legacy contents")
        assertThat(brandBulkProductsFileStore.getFromS3(DOCUMENT_ID, byteRange = 0L..5L)?.use { it.readAllBytes() })
            .isEqualTo("legacy".toByteArray())
        assertThat(brandBulkProductsFileStore.getObjectSizeInS3(DOCUMENT_ID)).isEqualTo(15)
        assertThat(brandBulkProductsFileStore.checkExistsInS3(DOCUMENT_ID)).isTrue()
        assertThat(signedUrlBucket()).isEqualTo(LEGACY_BUCKET_NAME)
    }

    @Test
    fun `reads return nothing when the document is in neither bucket`() {
        assertThat(brandBulkProductsFileStore.getFromS3(DOCUMENT_ID)).isNull()
        assertThat(brandBulkProductsFileStore.getObjectSizeInS3(DOCUMENT_ID)).isNull()
        assertThat(brandBulkProductsFileStore.checkExistsInS3(DOCUMENT_ID)).isFalse()
        assertThat(signedUrlBucket()).isNull()
    }

    @Test
    fun `reads ignore a legacy document after it is deleted`() {
        s3Client.put(bucketName = LEGACY_BUCKET_NAME, fileName = DOCUMENT_ID, content = "legacy contents")

        brandBulkProductsFileStore.deleteFromS3(DOCUMENT_ID)

        assertThat(s3Client.exists(LEGACY_BUCKET_NAME, DOCUMENT_ID)).isTrue()
        assertThat(brandBulkProductsFileStore.getFromS3(DOCUMENT_ID)).isNull()
        assertThat(brandBulkProductsFileStore.getObjectSizeInS3(DOCUMENT_ID)).isNull()
        assertThat(brandBulkProductsFileStore.checkExistsInS3(DOCUMENT_ID)).isFalse()
    }

    @Test
    fun `saving after deleting a legacy document clears the deletion`() {
        s3Client.put(bucketName = LEGACY_BUCKET_NAME, fileName = DOCUMENT_ID, content = "legacy contents")
        brandBulkProductsFileStore.deleteFromS3(DOCUMENT_ID)

        brandBulkProductsFileStore.saveToS3(DOCUMENT_ID, "new")
        assertThat(readContents()).isEqualTo("new")
        s3Client.deleteFile(BUCKET_NAME, DOCUMENT_ID)

        assertThat(readContents()).isEqualTo("legacy contents")
    }

    private fun readContents(): String? {
        return brandBulkProductsFileStore.getFromS3(DOCUMENT_ID)?.use { it.readAllBytes().decodeToString() }
    }

    private fun signedUrlBucket(): String? {
        return brandBulkProductsFileStore.getSignedDocumentUrl(DOCUMENT_ID, "products.xlsx")?.pathSegments?.first()
    }
}
