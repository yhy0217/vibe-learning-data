package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo.Companion.codeForKey
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.external.DbBatchOperation
import com.faire.images.GIFTestUtil
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRun.ImportType.BULK_UPLOADER
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val IMAGE_BUCKET_NAME = "faire-us-east-1-test-catalogs-brandimagestore"
private const val UNSUPPORTED_IMAGE_TYPE_WITH_WEBP_KEY = "xlsx_bulk_uploader.error.unsupported_image_type_with_webp"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: RealBrandBulkProductService

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var dbBatchOperationFactory: DbBatchOperation.Factory

    @Inject
    private lateinit var dbBulkProductImportRunFactory: DbCatalogsBulkProductImportRun.Factory

    @Inject
    private lateinit var brandBulkProductImageFileStore: BrandBulkProductImageFileStore

    private lateinit var brandToken: Token<BRAND>
    private lateinit var runToken: Token<BULK_PRODUCT_IMPORT_RUN>

    @BeforeEach
    fun setUp() {
        brandToken = brandBuilderProvider.get().build().token
        runToken = Token.generate()
        val userToken = Token.generate<USER>()
        transactor.callPrimary { session ->
            dbBulkProductImportRunFactory.create(
                session = session,
                token = runToken,
                documentId = "run-document",
                brandToken = brandToken,
                userToken = userToken,
                type = BULK_UPLOADER,
                batchOperationToken = dbBatchOperationFactory.create(session, userToken).token,
            )
        }
    }

    @Test
    fun `can save images`() {
        val imageContent = GIFTestUtil.getByteArray()
        val newFileName = (
            service.saveImage(
                brandToken = brandToken,
                bulkProductImportRunToken = runToken,
                fileName = "myfile.jpg",
                inputStream = imageContent.inputStream(),
            ) as SaveImageResult.Success
            ).name

        val s3Object = amazonS3.getObject(
            bucketName = IMAGE_BUCKET_NAME,
            key = "$brandToken/${runToken.id}/$newFileName",
        )

        assertThat(s3Object.objectContent.readAllBytes()).isEqualTo(imageContent)
    }

    @Test
    fun `file name is modified properly`() {
        val newFileName = (
            service.saveImage(
                brandToken = brandToken,
                bulkProductImportRunToken = runToken,
                fileName = "My File.jpg",
                inputStream = GIFTestUtil.getInputStream(),
            ) as SaveImageResult.Success
            ).name

        assertThat(newFileName).isEqualTo("my_file.jpg")
    }

    @Test
    fun `invalid images get rejected`() {
        val result = service.saveImage(
            brandToken = brandToken,
            bulkProductImportRunToken = runToken,
            fileName = "myfile.jpg",
            inputStream = "hello world".byteInputStream(),
        ) as SaveImageResult.Error

        assertThat(result.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
        assertThat(result.error).isEqualTo(
            BulkImportError(
                englishMessage = "This image format isn’t supported. Save the image as a JPG, PNG, or WebP and upload again.",
                localizedMessage = "This image format isn’t supported. Save the image as a JPG, PNG, or WebP and upload again.",
                key = UNSUPPORTED_IMAGE_TYPE_WITH_WEBP_KEY,
                code = codeForKey(UNSUPPORTED_IMAGE_TYPE_WITH_WEBP_KEY),
            ),
        )

        assertThat(brandBulkProductImageFileStore.getImageKeys(brandToken, runToken)).isEmpty()
    }
}
