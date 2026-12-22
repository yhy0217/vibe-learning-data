package com.faire.catalogs.bulk_products

import com.amazonaws.AmazonServiceException
import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.file_stores.BrandStagingImageFileStore
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.metrics.BulkImageBatchFileMetric
import com.faire.catalogs.bulk_products.metrics.BulkImageBatchFileMetric.Outcome
import com.faire.catalogs.bulk_products.metrics.BulkImageIngestionLabelScope
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.ImageBatchFailureCodeResolver
import com.faire.catalogs.bulk_products.service.PhotoUploadFile
import com.faire.catalogs.bulk_products.service.PhotoUploadFileResult
import com.faire.catalogs.bulk_products.service.PhotoUploadsSaver
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.bulk_products.service.key
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.documents.FakeInternalDocumentServiceApi
import com.faire.documents.InternalDocumentClient
import com.faire.localization.StringTranslator
import com.faire.proto.data.ImageBatchUploadFailureCode
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES
import com.faire.proto.data.ImageBatchUploadFailureCode.IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import javax.imageio.ImageIO

private const val BUCKET_NAME = "faire-us-east-1-test-catalogs-brandimagestore"
private const val FOLDER_USAGE_LOG = "Photo uploads folder usage"
private const val FILE_FAILURE_LOG = "Could not upload image during bulk upload"
private const val MAX_PHOTO_SIZE_IN_BYTES = 50 * 1024 * 1024
private val SAVE_FAILURE_LOG_KEYS = setOf("save-failure-cause", "s3-status-code", "s3-error-code", "exception-class")
private val SAVED: ImageBatchUploadFailureCode? = null
private val PHOTO = jpeg()
private val OTHER_PHOTO = png()

internal enum class FolderCap {
    PHOTO_CAP,
    BYTE_CAP,
}

internal class ConflictCase(
    private val name: String,
    val conflicts: Int,
    val concurrentPhoto: ByteArray?,
    val expected: ImageBatchUploadFailureCode?,
    val stored: ByteArray?,
) {
    override fun toString(): String = name
}

private object RealBrandBulkProductServicePhotoUploadsComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class RealBrandBulkProductServicePhotoUploadsComponentTest {

    @MiskTestModule
    private val module = RealBrandBulkProductServicePhotoUploadsComponentTestModule

    @Inject
    private lateinit var amazonS3: FakeAmazonS3

    @Inject
    private lateinit var stagingImageFileStore: BrandStagingImageFileStore

    @Inject
    private lateinit var bulkProductImageValidator: BulkProductImageValidator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment

    @Inject
    private lateinit var internalDocumentServiceApi: FakeInternalDocumentServiceApi

    @Inject
    private lateinit var internalDocumentClient: InternalDocumentClient

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val brandToken = Token.generate<BRAND>()
    private lateinit var documentToken: Token<DOCUMENT>

    private var conflictingPuts = 0
    private var putsFail = false
    private var photoStoredByConflictingPut: ByteArray? = null
    private var hashReadsFail = false
    private var unlistedFolderBytes = 0L

    private val service by lazy {
        val stagingStore = spyk(stagingImageFileStore)
        every { stagingStore.saveIfAbsent(any(), any(), any(), any()) } answers {
            if (putsFail) throw s3Error(HttpURLConnection.HTTP_UNAVAILABLE)
            if (conflictingPuts > 0) {
                conflictingPuts--
                photoStoredByConflictingPut?.let { stagingImageFileStore.saveIfAbsent(firstArg(), secondArg(), it, sha256Of(it)) }
                throw s3Error(HttpURLConnection.HTTP_CONFLICT)
            }
            callOriginal()
        }
        every { stagingStore.listWithSizes(any(), any()) } answers {
            val listing = callOriginal()
            if (unlistedFolderBytes == 0L) listing else listing + (secondArg<String>() + "filler.jpg" to unlistedFolderBytes)
        }
        every { stagingStore.getContentSha256(any(), any()) } answers {
            if (hashReadsFail) throw s3Error(HttpURLConnection.HTTP_UNAVAILABLE)
            callOriginal()
        }
        RealBrandBulkProductService(
            bulkProductUploadPeteRecorder = mockk(relaxed = true),
            brandBulkProductExportSizeChecker = mockk(relaxed = true),
            sessionDataProvider = mockk(relaxed = true),
            bulkProductsExportGenerator = mockk(relaxed = true),
            bulkProductsValidationOnlyTemplateGenerator = mockk(relaxed = true),
            importRunFactory = mockk(relaxed = true),
            transactor = mockk(relaxed = true),
            batchOperationFactory = mockk(relaxed = true),
            jobPublisher = mockk(relaxed = true),
            wireAdapter = mockk(relaxed = true),
            clock = mockk(relaxed = true),
            brandBulkProductsFileStore = mockk(relaxed = true),
            brandBulkProductImageFileStore = mockk(relaxed = true),
            settings = settings,
            entityLevelBulkProductImportRunLogIteratorFactory = mockk(relaxed = true),
            shopPreferencesFetcher = mockk(relaxed = true),
            brandExportedCatalogFileStore = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = mockk(relaxed = true),
            actionScopedManuallySetBrandTokenForBulkUpload = mockk(relaxed = true),
            documentClassifier = mockk(relaxed = true),
            internalUserIdentityClient = mockk(relaxed = true),
            internalDocumentClient = internalDocumentClient,
            internalBrandCatalogUpdateRequisitionClient = mockk(relaxed = true),
            bulkProductImportRunSubmitter = mockk(relaxed = true),
            photoUploadsSaver = PhotoUploadsSaver(
                brandBulkProductImageFileStore = BrandBulkProductImageFileStore(
                    brandStagingImageFileStore = stagingStore,
                    bulkProductImageValidator = bulkProductImageValidator,
                    stringTranslator = stringTranslator,
                    llmBulkUploadAndActionsExperiment = llmBulkUploadAndActionsExperiment,
                ),
                bulkProductImageValidator = bulkProductImageValidator,
                stringTranslator = stringTranslator,
                llmBulkUploadAndActionsExperiment = llmBulkUploadAndActionsExperiment,
                internalDocumentClient = internalDocumentClient,
                settings = settings,
            ),
        )
    }

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, true)
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, true)
        documentToken = internalDocumentServiceApi.addDocument(fileName = "shopify-export.csv")
        TestInfoAppender.reset()
    }

    @Test
    fun `is a bad request and writes nothing when the setting is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)

        assertThatThrownBy { save("shirt.jpg" to jpeg()) }.isBadRequest()

        assertThat(storedNames()).isEmpty()
    }

    @Test
    fun `is a bad request and writes nothing for an unknown document`() {
        documentToken = Token.generate()

        assertThatThrownBy { save("shirt.jpg" to jpeg()) }.isBadRequest()

        assertThat(storedNames()).isEmpty()
    }

    @Test
    fun `saves JPEG, PNG and WebP photos under their normalized names in the catalogs bucket`() {
        val photo = jpeg()

        val results = save("Red Shirt.jpg" to photo, "hat.png" to png(), "scarf.webp" to webp())

        assertThat(results.codes()).containsExactly("Red Shirt.jpg" to SAVED, "hat.png" to SAVED, "scarf.webp" to SAVED)
        assertThat(results.map { (it.result as SaveImageResult.Success).name })
            .containsExactly("red_shirt.jpg", "hat.png", "scarf.webp")
        assertThat(storedNames()).containsExactlyInAnyOrder("red_shirt.jpg", "hat.png", "scarf.webp")
        assertThat(storedBytes("red_shirt.jpg")).isEqualTo(photo)
    }

    @Test
    fun `saves nothing for other types, metadata or broken names, or a photo one byte over the size limit`() {
        val results = save(
            "a.gif" to imageBytes("gif"),
            "b.tiff" to imageBytes("tiff"),
            "c.jpg" to "%PDF-1.7\n%âãÏÓ\n1 0 obj\n".toByteArray(),
            "d.jpg" to gzip(jpeg()),
            "._e.jpg" to jpeg(),
            ". f.jpg" to jpeg(),
            "g.svg" to "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1\" height=\"1\"/>".toByteArray(),
            "big.jpg" to jpeg().copyOf(MAX_PHOTO_SIZE_IN_BYTES + 1),
        )

        assertThat(results.codes()).containsExactly(
            "a.gif" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT,
            "b.tiff" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT,
            "c.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT,
            "d.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT,
            "._e.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
            ". f.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
            "g.svg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_UNSUPPORTED_FORMAT,
            "big.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_TOO_MANY_BYTES,
        )
        assertThat(storedNames()).isEmpty()
    }

    @Test
    fun `the same photo sent twice succeeds both times and keeps one object`() {
        val photo = jpeg()

        val firstResults = save("shirt.jpg" to photo, "shirt.jpg" to photo)
        val retriedResults = save("shirt.jpg" to photo)

        assertThat(firstResults.codes() + retriedResults.codes()).containsOnly("shirt.jpg" to SAVED)
        assertThat(storedNames()).containsExactly("shirt.jpg")
    }

    @Test
    fun `a different photo under a stored name is a duplicate name and keeps the stored photo`() {
        val photo = jpeg()
        save("shirt.jpg" to photo)

        val results = save("Shirt.jpg" to png(), "hat.jpg" to photo, "hat.jpg" to png())

        assertThat(results.codes()).containsExactly(
            "Shirt.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME,
            "hat.jpg" to SAVED,
            "hat.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME,
        )
        assertThat((results.first().result as SaveImageResult.Error).error.englishMessage)
            .isEqualTo("Duplicate image file name")
        assertThat(storedBytes("shirt.jpg")).isEqualTo(photo)
        assertThat(storedBytes("hat.jpg")).isEqualTo(photo)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("folderCaps")
    fun `a folder at its cap fails a new photo and still accepts a photo it holds`(cap: FolderCap) {
        save("shirt.jpg" to PHOTO)
        when (cap) {
            FolderCap.PHOTO_CAP -> repeat(PhotoUploads.MAX_PHOTOS_PER_FOLDER - 1) { putPhoto("filler-$it.jpg", "x") }
            FolderCap.BYTE_CAP -> unlistedFolderBytes = PhotoUploads.MAX_BYTES_PER_FOLDER - PHOTO.size
        }

        val results = save("new.jpg" to OTHER_PHOTO, "shirt.jpg" to PHOTO)

        assertThat(results.codes()).containsExactly(
            "new.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
            "shirt.jpg" to SAVED,
        )
        // A full folder can hide an unintended write beyond the first page of keys.
        assertThat(amazonS3.doesObjectExist(BUCKET_NAME, photoKey("new.jpg"))).isFalse()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `logs the folder usage after the request without any file name`() {
        listOf("a.jpg", "b.jpg", "c.jpg").forEach { putPhoto(it, "x".repeat(100)) }
        val first = jpeg()
        val second = png()

        save("first.jpg" to first, "second.png" to second, "third.gif" to imageBytes("gif"))

        val usageLog = TestInfoAppender.takeLastEntryContaining { it.message == FOLDER_USAGE_LOG }!!
        assertThat(usageLog.metadata)
            .containsEntry("brand-token", brandToken.id)
            .containsEntry("document-token", documentToken.id)
            .containsEntry("folder-photo-count", 5)
            .containsEntry("folder-bytes", 300L + first.size + second.size)
            .containsEntry("saved-count", 2)
            .containsEntry("failed-count", 1)
            .containsOnlyKeys("brand-token", "document-token", "folder-photo-count", "folder-bytes", "saved-count", "failed-count")
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `records each file and logs a failed one with its document and an escaped, shortened name`() {
        val longName = "bad\u0007" + "x".repeat(200) + ".jpg"

        save("shirt.jpg" to jpeg(), "hat.gif" to imageBytes("gif"), longName to jpeg())

        imageBatchFileMetric(Outcome.SAVED, reason = null).hasCountOf(1)
        imageBatchFileMetric(Outcome.REJECTED, BulkImageFailureReason.UNSUPPORTED_FORMAT).hasCountOf(1)
        imageBatchFileMetric(Outcome.REJECTED, BulkImageFailureReason.SAVE_FAILED).hasCountOf(1)
        val failureLog = TestInfoAppender.takeLastEntryContaining { it.message == FILE_FAILURE_LOG }!!
        assertThat(failureLog.metadata)
            .containsEntry("document-token", documentToken.id)
            .containsEntry("reason", BulkImageFailureReason.SAVE_FAILED.name)
            .containsEntry("file-name", "bad\\u0007" + "x".repeat(96))
            .doesNotContainKey("bulk-product-import-run-token")
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("conflictCases")
    fun `a conflicting put is retried once and ends by the retry's result without throwing`(case: ConflictCase) {
        conflictingPuts = case.conflicts
        photoStoredByConflictingPut = case.concurrentPhoto

        val results = save("shirt.jpg" to PHOTO, "hat.png" to OTHER_PHOTO)

        assertThat(results.codes()).containsExactly("shirt.jpg" to case.expected, "hat.png" to SAVED)
        val storedPhoto = if ("shirt.jpg" in storedNames()) storedBytes("shirt.jpg") else null
        assertThat(storedPhoto).isEqualTo(case.stored)
    }

    @Test
    fun `a failed hash read fails the photo as a failed save, not a duplicate name`() {
        val photo = jpeg()
        save("shirt.jpg" to photo)
        hashReadsFail = true

        val results = save("shirt.jpg" to photo)

        assertThat(results.codes()).containsExactly("shirt.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a failed save logs whether a full folder, a failed put or a failed hash read caused it`() {
        unlistedFolderBytes = PhotoUploads.MAX_BYTES_PER_FOLDER
        val folderCapResults = save("full.jpg" to PHOTO)
        val folderCapLog = lastSaveFailureLog()
        unlistedFolderBytes = 0L

        putsFail = true
        val putResults = save("outage.jpg" to PHOTO)
        val putLog = lastSaveFailureLog()
        putsFail = false

        save("stored.jpg" to PHOTO)
        hashReadsFail = true
        val hashReadResults = save("stored.jpg" to PHOTO)
        val hashReadLog = lastSaveFailureLog()

        assertThat(folderCapResults.codes() + putResults.codes() + hashReadResults.codes()).containsExactly(
            "full.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
            "outage.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
            "stored.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
        )
        assertThat(folderCapLog).containsExactlyEntriesOf(mapOf("save-failure-cause" to "FOLDER_CAP"))
        assertThat(putLog).containsExactlyEntriesOf(s3FailureLog(cause = "PUT"))
        assertThat(hashReadLog).containsExactlyEntriesOf(s3FailureLog(cause = "HASH_READ"))
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `a name with a bidi mark fails the name check and is logged escaped`() {
        val results = save("shirt\u202Egpj.jpg" to jpeg())

        assertThat(results.codes()).containsExactly("shirt\u202Egpj.jpg" to IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED)
        val failureLog = TestInfoAppender.takeLastEntryContaining { it.message == FILE_FAILURE_LOG }!!
        assertThat(failureLog.metadata)
            .containsEntry("file-name", "shirt\\u202egpj.jpg")
            .containsEntry("save-failure-cause", "NAME_CHECK")
    }

    private fun lastSaveFailureLog(): Map<String, Any> {
        val failureLog = TestInfoAppender.takeLastEntryContaining { it.message == FILE_FAILURE_LOG }!!
        return failureLog.metadata.filterKeys { it in SAVE_FAILURE_LOG_KEYS }
    }

    private fun s3FailureLog(cause: String): Map<String, Any> {
        return mapOf(
            "save-failure-cause" to cause,
            "s3-status-code" to HttpURLConnection.HTTP_UNAVAILABLE,
            "s3-error-code" to "ServiceUnavailable",
            "exception-class" to "AmazonServiceException",
        )
    }

    private fun save(vararg files: Pair<String, ByteArray>): List<PhotoUploadFileResult> {
        return service.savePhotoUploads(
            brandToken = brandToken,
            documentToken = documentToken,
            files = files.map { (name, bytes) -> PhotoUploadFile(utf8FileName = name, bytes = bytes) },
        )
    }

    private fun List<PhotoUploadFileResult>.codes(): List<Pair<String, ImageBatchUploadFailureCode?>> {
        return map { file ->
            file.utf8FileName to (file.result as? SaveImageResult.Error)?.let { ImageBatchFailureCodeResolver.resolve(it.reason) }
        }
    }

    private fun imageBatchFileMetric(
        outcome: Outcome,
        reason: BulkImageFailureReason?,
    ): MetricAssert.CounterAssert<BulkImageBatchFileMetric, Long> {
        return assertThatMetric(BulkImageBatchFileMetric).withLabels(
            BulkImageBatchFileMetric.Labels.OUTCOME withValue outcome,
            BulkImageBatchFileMetric.Labels.REASON withValue reason,
            BulkImageIngestionLabelScope.Labels.CORE_IMPROVEMENTS withValue true,
        )
    }

    private fun putPhoto(name: String, content: String) {
        amazonS3.putObject(BUCKET_NAME, photoKey(name), content)
    }

    private fun photoKey(name: String): String = "${brandToken.id}/photo-uploads/${documentToken.id}/$name"

    private fun storedNames(): List<String> {
        return amazonS3.listObjects(BUCKET_NAME, photoKey("")).objectSummaries.map { it.key.removePrefix(photoKey("")) }
    }

    private fun storedBytes(name: String): ByteArray = amazonS3.getObject(BUCKET_NAME, photoKey(name)).objectContent.readAllBytes()

    companion object {
        @JvmStatic
        fun folderCaps(): List<FolderCap> = FolderCap.entries

        @JvmStatic
        fun conflictCases(): List<ConflictCase> = listOf(
            ConflictCase("retry saves", conflicts = 1, concurrentPhoto = null, expected = SAVED, stored = PHOTO),
            ConflictCase("same photo saved meanwhile", conflicts = 1, concurrentPhoto = PHOTO, expected = SAVED, stored = PHOTO),
            ConflictCase(
                "other photo saved meanwhile",
                conflicts = 1,
                concurrentPhoto = OTHER_PHOTO,
                expected = IMAGE_BATCH_UPLOAD_FAILURE_CODE_DUPLICATE_FILE_NAME,
                stored = OTHER_PHOTO,
            ),
            ConflictCase(
                "retry conflicts too",
                conflicts = 2,
                concurrentPhoto = null,
                expected = IMAGE_BATCH_UPLOAD_FAILURE_CODE_SAVE_FAILED,
                stored = null,
            ),
        )
    }
}

private fun sha256Of(bytes: ByteArray): String {
    return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

private fun s3Error(statusCode: Int): AmazonServiceException {
    return AmazonServiceException("S3 error").apply {
        this.statusCode = statusCode
        if (statusCode == HttpURLConnection.HTTP_UNAVAILABLE) errorCode = "ServiceUnavailable"
    }
}

private fun jpeg(): ByteArray = imageBytes("jpg")

private fun png(): ByteArray = imageBytes("png")

private fun imageBytes(format: String): ByteArray {
    val output = ByteArrayOutputStream()
    check(ImageIO.write(BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), format, output)) { "No writer for $format" }
    return output.toByteArray()
}

private fun webp(): ByteArray {
    val payload = byteArrayOf(0, 0, 0, 0x9D.toByte(), 0x01, 0x2A, 2, 0, 3, 0)
    val chunkSize = byteArrayOf(payload.size.toByte(), 0, 0, 0)
    val riffSize = byteArrayOf((4 + 8 + payload.size).toByte(), 0, 0, 0)
    return "RIFF".toByteArray() + riffSize + "WEBP".toByteArray() + "VP8 ".toByteArray() + chunkSize + payload
}

private fun gzip(bytes: ByteArray): ByteArray {
    val output = ByteArrayOutputStream()
    GZIPOutputStream(output).use { it.write(bytes) }
    return output.toByteArray()
}
