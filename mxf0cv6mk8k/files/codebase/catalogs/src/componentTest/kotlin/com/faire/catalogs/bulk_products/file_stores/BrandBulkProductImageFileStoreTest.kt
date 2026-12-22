package com.faire.catalogs.bulk_products.file_stores

import com.amazonaws.AmazonServiceException
import com.amazonaws.services.s3.AmazonS3
import com.amazonaws.services.s3.model.CopyObjectRequest
import com.amazonaws.services.s3.model.CopyObjectResult
import com.amazonaws.services.s3.model.ObjectMetadata
import com.amazonaws.services.s3.model.PutObjectRequest
import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.images.PhotoUploadHashReadException
import com.faire.catalogs.bulk_products.images.PhotoUploadObject
import com.faire.catalogs.bulk_products.images.PhotoUploadSaveOutcome
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.images.FakeInternalImageServiceApi
import com.faire.persistence.Transactor
import com.google.inject.Injector
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import javax.imageio.ImageIO

private const val BUCKET_NAME = "faire-us-east-1-test-catalogs-brandimagestore"
private const val LEGACY_BUCKET_NAME = "faire-us-east-1-test-brandimagestore"
private const val S3_LIST_PAGE_SIZE = 1_000
private const val MAX_IMAGE_DIMENSION_PIXELS = 12_000

private object BrandBulkProductImageFileStoreTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BrandBulkProductImageFileStoreTest {
    @MiskTestModule
    private val module = BrandBulkProductImageFileStoreTestModule

    @Inject
    private lateinit var imageFileStore: BrandBulkProductImageFileStore

    @Inject
    private lateinit var stagingImageFileStore: BrandStagingImageFileStore

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var injector: Injector

    private val runToken: Token<BULK_PRODUCT_IMPORT_RUN> = Token.generate()

    private val documentToken: Token<DOCUMENT> = Token.generate()

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
    }

    @Test
    fun `the staging bucket is the us-east-1 catalogs-brandimagestore bucket`() {
        assertThat(stagingImageFileStore.getBucketName()).isEqualTo(BUCKET_NAME)
        assertThat(stagingImageFileStore.getLegacyBucketName()).isEqualTo(LEGACY_BUCKET_NAME)
    }

    @Test
    fun `save stores the image under the brand token and run token and returns the bytes read`() {
        val image = pngBytes(width = 10, height = 10)

        val bytesRead = stagingImageFileStore.save(brandToken, "${runToken.id}/shirt.png", image.inputStream())

        assertThat(bytesRead).isEqualTo(image.size)
        assertThat(storedBytes(stagedKey("shirt.png"))).isEqualTo(image)
    }

    @Test
    fun `save validates and stores an image`() {
        val image = pngBytes(width = 10, height = 10)

        val result = imageFileStore.save(brandToken, runToken, "shirt.png", image.inputStream())

        assertThat(result).isInstanceOfSatisfying(SaveImageResult.Success::class.java) {
            assertThat(it.name).isEqualTo("shirt.png")
        }
        assertThat(storedBytes(stagedKey("shirt.png"))).isEqualTo(image)
    }

    @Test
    fun `save rejects a file that is not an image without storing it`() {
        val result = imageFileStore.save(brandToken, runToken, "notes.txt", "not an image".byteInputStream())

        assertThat(result).isInstanceOfSatisfying(SaveImageResult.Error::class.java) {
            assertThat(it.error.key).isEqualTo("xlsx_bulk_uploader.error.unsupported_image_type_with_webp")
        }
        assertThat(amazonS3.doesObjectExist(BUCKET_NAME, stagedKey("notes.txt"))).isFalse()
    }

    @Test
    fun `save deletes an image that fails the dimension check after it is stored`() {
        val image = pngBytes(width = MAX_IMAGE_DIMENSION_PIXELS + 1, height = 1)

        val result = imageFileStore.save(brandToken, runToken, "wide.png", image.inputStream())

        assertThat(result).isInstanceOfSatisfying(SaveImageResult.Error::class.java) {
            assertThat(it.error.key).isEqualTo("xlsx_bulk_uploader.error.image_dimension_too_large")
        }
        assertThat(amazonS3.doesObjectExist(BUCKET_NAME, stagedKey("wide.png"))).isFalse()
    }

    @Test
    fun `save returns the unexpected error when storing the image throws`() {
        val stream = FailingAfterResetInputStream(pngBytes(width = 10, height = 10))

        val result = imageFileStore.save(brandToken, runToken, "broken.png", stream)

        assertThat(TestErrorAppender.takeMessages()).anySatisfy {
            assertThat(it).contains("Failed to upload file $BUCKET_NAME/${stagedKey("broken.png")}")
        }
        assertThat(result).isInstanceOfSatisfying(SaveImageResult.Error::class.java) {
            assertThat(it.error.key).isEqualTo("xlsx_bulk_uploader.error.image_unexpected_error")
            assertThat(it.error.englishMessage).isEqualTo(
                "Something went wrong while processing broken.png. Upload your file again. If it keeps happening, use a different image " +
                    "file or link.",
            )
        }
    }

    @Test
    fun `getImageKeys lists every key of the run across pages and strips the run prefix`() {
        val keyCount = S3_LIST_PAGE_SIZE + 5
        val expectedKeys = (1..keyCount).map { "image-$it.png" }
        for (key in expectedKeys) {
            amazonS3.putObject(BUCKET_NAME, stagedKey(key), "image")
        }
        amazonS3.putObject(BUCKET_NAME, "${brandToken.id}/${Token.generate<BULK_PRODUCT_IMPORT_RUN>().id}/other.png", "x")
        amazonS3.putObject(BUCKET_NAME, "${Token.generate<BRAND>().id}/${runToken.id}/other.png", "x")

        val keys = imageFileStore.getImageKeys(brandToken, runToken)

        assertThat(keys).containsExactlyInAnyOrderElementsOf(expectedKeys)
    }

    @Test
    fun `getImageKeys includes keys still in the legacy bucket`() {
        amazonS3.putObject(BUCKET_NAME, stagedKey("new.png"), "image")
        amazonS3.putObject(LEGACY_BUCKET_NAME, stagedKey("old.png"), "image")

        val keys = imageFileStore.getImageKeys(brandToken, runToken)

        assertThat(keys).containsExactlyInAnyOrder("new.png", "old.png")
    }

    @Test
    fun `getImageKeys ignores keys of a run whose id starts with this run's id in both buckets`() {
        amazonS3.putObject(BUCKET_NAME, stagedKey("mine.png"), "image")
        amazonS3.putObject(BUCKET_NAME, "${longerRunFolder()}/other.png", "image")
        amazonS3.putObject(LEGACY_BUCKET_NAME, "${longerRunFolder()}/legacy-other.png", "image")

        assertThat(imageFileStore.getImageKeys(brandToken, runToken)).containsExactly("mine.png")
    }

    @Test
    fun `getImageKeys hides legacy keys deleted for the run and still lists its other legacy keys`() {
        amazonS3.putObject(LEGACY_BUCKET_NAME, stagedKey("deleted.png"), "image")
        amazonS3.putObject(LEGACY_BUCKET_NAME, stagedKey("kept.png"), "image")
        amazonS3.putObject(LEGACY_BUCKET_NAME, "${longerRunFolder()}/deleted.png", "image")

        imageFileStore.delete(brandToken, runToken, "deleted.png")

        assertThat(imageFileStore.getImageKeys(brandToken, runToken)).containsExactly("kept.png")
        assertThat(stagingImageFileStore.getImageKeys(brandToken, null))
            .containsExactlyInAnyOrder("${runToken.id}/kept.png", "${runToken.id}X/deleted.png")
    }

    @Test
    fun `save writes only to the new bucket`() {
        imageFileStore.save(brandToken, runToken, "shirt.png", pngBytes(width = 10, height = 10).inputStream())

        assertThat(amazonS3.doesObjectExist(BUCKET_NAME, stagedKey("shirt.png"))).isTrue()
        assertThat(amazonS3.doesObjectExist(LEGACY_BUCKET_NAME, stagedKey("shirt.png"))).isFalse()
    }

    @Test
    fun `delete removes the image of the run`() {
        imageFileStore.save(brandToken, runToken, "shirt.png", pngBytes(width = 10, height = 10).inputStream())

        imageFileStore.delete(brandToken, runToken, "shirt.png")

        assertThat(amazonS3.doesObjectExist(BUCKET_NAME, stagedKey("shirt.png"))).isFalse()
        assertThat(imageFileStore.getImageKeys(brandToken, runToken)).isEmpty()
    }

    @Test
    fun `moveToImageBucket uploads the image as the brand owner and sets its sequence`() {
        val ownerUserToken = transactor.callPrimaryReadOnly { session ->
            BrandQueries.findByToken(session, brandToken).ownerUserToken
        }
        imageFileStore.save(brandToken, runToken, "shirt.png", pngBytes(width = 10, height = 10).inputStream())

        val image = imageFileStore.moveToImageBucket(brandToken, runToken, "shirt.png", sequence = 3)

        val movedImage = checkNotNull(image)
        assertThat(movedImage.sequence).isEqualTo(3)
        val imageToken = checkNotNull(movedImage.token).toToken<IMAGE>()
        val uploadedImage = internalImageServiceApi.images.getValue(imageToken)
        assertThat(uploadedImage.ownerUserToken).isEqualTo(ownerUserToken?.id)
        assertThat(uploadedImage.sequence).isEqualTo(3)
        val localSequence = transactor.callPrimaryReadOnly { session ->
            ImageQueries.findByToken(session, imageToken).sequence
        }
        assertThat(localSequence).isEqualTo(3)
    }

    @Test
    fun `moveToImageBucket reads an image that is only in the legacy bucket`() {
        val bytes = pngBytes(width = 10, height = 10)
        amazonS3.putObject(PutObjectRequest(LEGACY_BUCKET_NAME, stagedKey("old.png"), ByteArrayInputStream(bytes), ObjectMetadata()))

        val image = imageFileStore.moveToImageBucket(brandToken, runToken, "old.png", sequence = 2)

        val movedImage = checkNotNull(image)
        assertThat(movedImage.sequence).isEqualTo(2)
        assertThat(internalImageServiceApi.images).hasSize(1)
    }

    @Test
    fun `delete hides an image that is only in the legacy bucket`() {
        amazonS3.putObject(LEGACY_BUCKET_NAME, stagedKey("old.png"), "image")

        imageFileStore.delete(brandToken, runToken, "old.png")

        assertThat(amazonS3.doesObjectExist(LEGACY_BUCKET_NAME, stagedKey("old.png"))).isTrue()
        assertThat(imageFileStore.getImageKeys(brandToken, runToken)).isEmpty()
        assertThat(imageFileStore.moveToImageBucket(brandToken, runToken, "old.png", sequence = 1)).isNull()
        assertThat(internalImageServiceApi.images).isEmpty()
    }

    @Test
    fun `saving an image again after deleting its legacy copy clears the deletion`() {
        amazonS3.putObject(
            PutObjectRequest(
                LEGACY_BUCKET_NAME,
                stagedKey("old.png"),
                ByteArrayInputStream(pngBytes(width = 10, height = 10)),
                ObjectMetadata(),
            ),
        )
        imageFileStore.delete(brandToken, runToken, "old.png")

        imageFileStore.save(brandToken, runToken, "old.png", pngBytes(width = 10, height = 10).inputStream())

        assertThat(imageFileStore.getImageKeys(brandToken, runToken)).containsExactly("old.png")
        amazonS3.deleteObject(BUCKET_NAME, stagedKey("old.png"))

        assertThat(imageFileStore.getImageKeys(brandToken, runToken)).containsExactly("old.png")
        assertThat(imageFileStore.moveToImageBucket(brandToken, runToken, "old.png", sequence = 1)).isNotNull()
    }

    @Test
    fun `moveToImageBucket returns null when the key is missing`() {
        val image = imageFileStore.moveToImageBucket(brandToken, runToken, "missing.png", sequence = 1)

        assertThat(image).isNull()
        assertThat(internalImageServiceApi.images).isEmpty()
    }

    @Test
    fun `savePhotoUpload stores the photo in the document folder of the catalogs bucket only`() {
        val photo = pngBytes(width = 10, height = 10)

        val outcome = imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", photo)

        assertThat(outcome).isEqualTo(PhotoUploadSaveOutcome.SAVED)
        assertThat(storedBytes(photoUploadKey("shirt.png"))).isEqualTo(photo)
        assertThat(amazonS3.doesObjectExist(LEGACY_BUCKET_NAME, photoUploadKey("shirt.png"))).isFalse()
    }

    @Test
    fun `savePhotoUpload of the same bytes again is already saved and keeps one object`() {
        val photo = pngBytes(width = 10, height = 10)
        imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", photo)

        val outcome = imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", photo)

        assertThat(outcome).isEqualTo(PhotoUploadSaveOutcome.ALREADY_SAVED)
        assertThat(imageFileStore.listPhotoUploads(brandToken, documentToken)).containsExactly(
            PhotoUploadObject(name = "shirt.png", sizeBytes = photo.size.toLong()),
        )
    }

    @Test
    fun `savePhotoUpload of different bytes under a stored name is name taken and keeps the stored photo`() {
        val photo = pngBytes(width = 10, height = 10)
        imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", photo)

        val outcome = imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", pngBytes(width = 20, height = 20))

        assertThat(outcome).isEqualTo(PhotoUploadSaveOutcome.NAME_TAKEN)
        assertThat(storedBytes(photoUploadKey("shirt.png"))).isEqualTo(photo)
    }

    @Test
    fun `savePhotoUpload under a name saved without a hash is name taken`() {
        stagingImageFileStore.save(brandToken, "photo-uploads/${documentToken.id}/shirt.png", "plain".byteInputStream())

        val outcome = imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", pngBytes(width = 10, height = 10))

        assertThat(outcome).isEqualTo(PhotoUploadSaveOutcome.NAME_TAKEN)
        assertThat(stagingImageFileStore.getContentSha256(brandToken, "photo-uploads/${documentToken.id}/missing.png")).isNull()
    }

    @Test
    fun `savePhotoUpload throws instead of reporting name taken when reading the stored hash fails`() {
        val photo = pngBytes(width = 10, height = 10)
        imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", photo)

        assertThatThrownBy { fileStoreWithFailingMetadataRead().savePhotoUpload(brandToken, documentToken, "shirt.png", photo) }
            .isInstanceOfSatisfying(PhotoUploadHashReadException::class.java) {
                assertThat((it.readError as AmazonServiceException).statusCode).isEqualTo(HttpURLConnection.HTTP_UNAVAILABLE)
            }
    }

    @Test
    fun `listPhotoUploads lists the document folder across pages and skips a document starting the same way`() {
        val names = (1..S3_LIST_PAGE_SIZE + 5).map { "photo-$it.png" }
        for (name in names) {
            amazonS3.putObject(BUCKET_NAME, photoUploadKey(name), "abc")
        }
        amazonS3.putObject(BUCKET_NAME, "${brandToken.id}/photo-uploads/${documentToken.id}0/other.png", "x")
        amazonS3.putObject(LEGACY_BUCKET_NAME, photoUploadKey("legacy.png"), "x")

        val photos = imageFileStore.listPhotoUploads(brandToken, documentToken)

        assertThat(photos).containsExactlyInAnyOrderElementsOf(names.map { PhotoUploadObject(name = it, sizeBytes = 3) })
    }

    @Test
    fun `copyPhotoUploadToRun writes the photo to the run key and keeps the source`() {
        val photo = pngBytes(width = 10, height = 10)
        imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", photo)

        imageFileStore.copyPhotoUploadToRun(brandToken, documentToken, "shirt.png", runToken)

        assertThat(storedBytes(stagedKey("shirt.png"))).isEqualTo(photo)
        assertThat(storedBytes(photoUploadKey("shirt.png"))).isEqualTo(photo)
        assertThat(amazonS3.doesObjectExist(LEGACY_BUCKET_NAME, stagedKey("shirt.png"))).isFalse()
        assertThat(imageFileStore.getImageKeys(brandToken, runToken)).containsExactly("shirt.png")
    }

    @Test
    fun `copyPhotoUploadToRun replaces a run photo of the same name`() {
        val photo = pngBytes(width = 10, height = 10)
        imageFileStore.save(brandToken, runToken, "shirt.png", pngBytes(width = 20, height = 20).inputStream())
        imageFileStore.savePhotoUpload(brandToken, documentToken, "shirt.png", photo)

        imageFileStore.copyPhotoUploadToRun(brandToken, documentToken, "shirt.png", runToken)

        assertThat(storedBytes(stagedKey("shirt.png"))).isEqualTo(photo)
    }

    @Test
    fun `copyPhotoUploadToRun sends one copy request within the catalogs bucket`() {
        val requests = mutableListOf<CopyObjectRequest>()
        val recordingAmazonS3 = mockk<AmazonS3> {
            every { copyObject(capture(requests)) } returns CopyObjectResult()
        }

        fileStoreWith(recordingAmazonS3).copyPhotoUploadToRun(brandToken, documentToken, "shirt.png", runToken)

        assertThat(requests).hasSize(1)
        val request = requests.single()
        assertThat(request.sourceBucketName).isEqualTo(BUCKET_NAME)
        assertThat(request.sourceKey).isEqualTo(photoUploadKey("shirt.png"))
        assertThat(request.destinationBucketName).isEqualTo(BUCKET_NAME)
        assertThat(request.destinationKey).isEqualTo(stagedKey("shirt.png"))
    }

    @Test
    fun `copyPhotoUploadToRun throws when the copy request fails`() {
        val failingAmazonS3 = mockk<AmazonS3> {
            every { copyObject(any<CopyObjectRequest>()) } throws slowDown()
        }

        assertThatThrownBy {
            fileStoreWith(failingAmazonS3).copyPhotoUploadToRun(brandToken, documentToken, "shirt.png", runToken)
        }.isInstanceOfSatisfying(AmazonServiceException::class.java) {
            assertThat(it.statusCode).isEqualTo(HttpURLConnection.HTTP_UNAVAILABLE)
        }
    }

    private fun fileStoreWithFailingMetadataRead(): BrandBulkProductImageFileStore {
        val failingAmazonS3 = mockk<AmazonS3> {
            every { getObjectMetadata(any<String>(), any<String>()) } throws slowDown()
        }
        return fileStoreWith(failingAmazonS3)
    }

    private fun slowDown(): AmazonServiceException {
        return AmazonServiceException("Slow Down").apply { statusCode = HttpURLConnection.HTTP_UNAVAILABLE }
    }

    private fun fileStoreWith(amazonS3: AmazonS3): BrandBulkProductImageFileStore {
        val stagingStore = BrandStagingImageFileStore(
            env = env,
            amazonS3 = amazonS3,
            transactor = transactor,
            internalImageClient = mockk(),
            imageEventConsumer = mockk(),
        )
        injector.injectMembers(stagingStore)
        return BrandBulkProductImageFileStore(
            brandStagingImageFileStore = stagingStore,
            bulkProductImageValidator = mockk(),
            stringTranslator = mockk(),
            llmBulkUploadAndActionsExperiment = mockk(),
        )
    }

    private fun stagedKey(name: String): String = "${brandToken.id}/${runToken.id}/$name"

    private fun longerRunFolder(): String = "${brandToken.id}/${runToken.id}X"

    private fun photoUploadKey(name: String): String = "${brandToken.id}/photo-uploads/${documentToken.id}/$name"

    private fun storedBytes(key: String): ByteArray = amazonS3.getObject(BUCKET_NAME, key).objectContent.readAllBytes()

    private fun pngBytes(width: Int, height: Int): ByteArray {
        val output = ByteArrayOutputStream()
        ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", output)
        return output.toByteArray()
    }

    private class FailingAfterResetInputStream(bytes: ByteArray) : InputStream() {
        private val delegate = ByteArrayInputStream(bytes)
        private var wasReset = false

        override fun markSupported(): Boolean = true

        override fun mark(readlimit: Int) = delegate.mark(readlimit)

        override fun reset() {
            delegate.reset()
            wasReset = true
        }

        override fun read(): Int {
            if (wasReset) throw IOException("simulated S3 failure")
            return delegate.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (wasReset) throw IOException("simulated S3 failure")
            return delegate.read(b, off, len)
        }
    }
}
