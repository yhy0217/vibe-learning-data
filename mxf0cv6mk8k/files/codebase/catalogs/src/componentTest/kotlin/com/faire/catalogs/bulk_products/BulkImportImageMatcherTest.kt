package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric.HostClass
import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric.Outcome
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric.Path
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.BulkImportSkippedImageNotes.CONVERSION_IMAGE_SKIPPED
import com.faire.catalogs.bulk_products.service.BulkImportSkippedImageNotes.EDIT_IMAGE_SKIPPED
import com.faire.catalogs.bulk_products.service.BulkImportSkippedImageNotes.REQUESTED_IMAGE_SKIPPED
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MISSING_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_SKIPPED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatus
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.StringTranslator
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_IMAGE_SKIPPED
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.resilience.Resilience
import com.faire.settings.Settings
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.time.Duration

private const val MATCHED_FILE_NAME = "photo.jpg"
private const val UNMATCHED_FILE_NAME = "missing.jpg"
private const val OPTION_FILE_NAME = "variant.jpg"
private const val BROKEN_URL = "https://cdn.example.com/broken.jpg"
private const val TIMED_OUT_URL = "https://cdn.example.com/slow.jpg"
private const val DROPBOX_URL = "https://www.dropbox.com/scl/fi/abc/hero.jpg?dl=1"
private const val ETSY_URL = "https://i.etsystatic.com/123/r/il/hero.jpg"
private const val CURRENT_IMAGE_URL = "https://cdn.example.com/current.jpg"
private const val UNMATCHED_REASON_KEY = "xlsx_bulk_uploader.error.failed_to_match_image_file_name"
private const val FETCH_FAILED_REASON_KEY = "xlsx_bulk_uploader.error.failed_to_fetch_image"
private const val DOWNLOAD_FAILURE_SUMMARY_MESSAGE = "Image downloads failed during bulk upload"
private const val DRIVE_FILE_URL = "https://drive.google.com/file/d/abc123/view?usp=sharing"
private const val DRIVE_DOWNLOAD_URL = "https://drive.google.com/uc?export=download&id=abc123"
private const val DRIVE_FOLDER_URL = "https://drive.google.com/drive/folders/xyz789"
private const val FOLDER_REASON_KEY = "xlsx_bulk_uploader.error.image_url_folder"
private const val DOWNLOADED_IMAGE_URL = "https://cdn.example.com/downloaded.jpg"
private const val HEAD_FORBIDDEN_URL = "https://storage.example.com/signed-for-get.jpg"
private const val TOO_LARGE_REASON_KEY = "xlsx_bulk_uploader.error.image_size_too_large"
private const val UNSUPPORTED_REASON_KEY = "xlsx_bulk_uploader.error.unsupported_image_type"
private const val UNSUPPORTED_WITH_WEBP_REASON_KEY = "xlsx_bulk_uploader.error.unsupported_image_type_with_webp"
private const val DEFAULT_MAX_IMAGE_SIZE_MB = 10
private const val LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB = 50
private const val BETWEEN_LIMITS_IMAGE_SIZE_MB = 30
private const val BYTES_PER_MB = 1024 * 1024
private const val MUCH_LARGER_BODY_MULTIPLIER = 3

private val SHORT_TIMEOUT_RETRY_WAIT = Duration.ofMillis(5)
private val ONE_PIXEL_GIF_HEADER = "GIF89a".toByteArray() + byteArrayOf(1, 0, 1, 0)
private val SMALL_GIF = ONE_PIXEL_GIF_HEADER.copyOf(64)

private object BulkImportImageMatcherTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<WireAdapter>().to<UncachedWireAdapter>()
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageMatcherTest {
    @MiskTestModule
    private val module = BulkImportImageMatcherTestModule

    @Inject
    private lateinit var fixture: BulkImportImageMatcherTestFixture

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var realBulkProductImageValidator: BulkProductImageValidator

    @Inject
    private lateinit var resilience: Resilience

    @Inject
    private lateinit var realSettings: Settings

    @Inject
    private lateinit var retryAfterRecorder: RetryAfterRecorder

    private val okHttpClientConfiguration = FakeOkHttpClientConfiguration()

    @Test
    fun `dry run matches uploaded filenames without persisting images`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val uploadedImageCount = mutableListOf<ByteArray>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("photo.jpg"),
            movedKeys = movedKeys,
            uploadedImageCount = uploadedImageCount,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf("photo.jpg"))

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(result!!.images).containsExactly(entry("photo.jpg", Image(url = "photo.jpg", sequence = 0L)))
        assertThat(movedKeys).isEmpty()
        assertThat(uploadedImageCount).isEmpty()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `dry run validates image urls without persisting images`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val uploadedImageCount = mutableListOf<ByteArray>()
        val downloadedUrls = mutableListOf<String>()
        val downloadRetryFlags = mutableListOf<Boolean>()
        val headRejectionGetFlags = mutableListOf<Boolean>()
        val shareLinkRewriteFlags = mutableListOf<Boolean>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            uploadedImageCount = uploadedImageCount,
            downloadedUrls = downloadedUrls,
            downloadRetryFlags = downloadRetryFlags,
            headRejectionGetFlags = headRejectionGetFlags,
            shareLinkRewriteFlags = shareLinkRewriteFlags,
            llmBulkUploadAndActionsEnabled = false,
        )
        val importLogger = RecordingImportLogger()
        val imageUrl = "https://cdn.example.com/hero.jpg"
        val row = fixture.imageRow(productImages = listOf(imageUrl))

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(result!!.images).containsExactly(entry(imageUrl, Image(url = imageUrl, sequence = 0L)))
        assertThat(downloadedUrls).containsExactly(imageUrl)
        assertThat(downloadRetryFlags).containsExactly(false)
        assertThat(headRejectionGetFlags).containsExactly(false)
        assertThat(shareLinkRewriteFlags).containsExactly(false)
        assertThat(uploadedImageCount).isEmpty()
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `dry run downloads a repeated image url only once`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            downloadedUrls = downloadedUrls,
        )
        val importLogger = RecordingImportLogger()
        val imageUrl = "https://cdn.example.com/hero.jpg"
        val firstRow = fixture.imageRow(productImages = listOf(imageUrl))
        val secondRow = fixture.imageRow(productImages = listOf(imageUrl)).copy(rowNumber = 1)

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(firstRow, secondRow),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(firstRow.productOrOptionData, secondRow.productOrOptionData),
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(result!!.images.keys).containsExactly(imageUrl)
        assertThat(downloadedUrls).containsExactly(imageUrl)
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `dry run reports unmatched image filenames`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf("missing.jpg"))

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(result).isNull()
        assertThat(importLogger.rowErrors).hasSize(1)
    }

    @Test
    fun `commit moves matched uploaded images into the image bucket`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("photo.jpg"),
            movedKeys = movedKeys,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf("photo.jpg"))

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = true,
        )

        assertThat(result!!.images).containsKey("photo.jpg")
        assertThat(movedKeys).containsExactly("photo.jpg")
    }

    @Test
    fun `skips an unmatched filename and drafts a new product with the matched images when the setting is on`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(MATCHED_FILE_NAME),
            movedKeys = movedKeys,
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(MATCHED_FILE_NAME, UNMATCHED_FILE_NAME))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), importLogger)

        with(result!!) {
            assertThat(images.keys).containsExactly(MATCHED_FILE_NAME)
            assertThat(processingWarnings).containsExactly(IMAGE_SKIPPED_SAVE_AS_DRAFT)
        }
        assertThat(movedKeys).containsExactly(MATCHED_FILE_NAME)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors).containsExactly(
            row to BulkImportError(
                englishMessage = fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, UNMATCHED_FILE_NAME, UNMATCHED_REASON_KEY),
                localizedMessage = fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, UNMATCHED_FILE_NAME, UNMATCHED_REASON_KEY),
                key = CONVERSION_IMAGE_SKIPPED,
                code = DRAFT_IMAGE_SKIPPED,
                columnIdentifier = PRODUCT_IMAGES.name,
            ),
        )
    }

    @Test
    fun `falls back to the missing image draft when every image reference is skipped`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadRetryFlags = mutableListOf<Boolean>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            failingUrls = setOf(BROKEN_URL),
            downloadRetryFlags = downloadRetryFlags,
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val productRow = fixture.imageRow(productImages = listOf(UNMATCHED_FILE_NAME))
        val optionRow = fixture.imageRow(productImages = listOf(), optionImage = BROKEN_URL).copy(rowNumber = 1)

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(productRow, optionRow), importLogger)

        with(result!!) {
            assertThat(images).isEmpty()
            assertThat(processingWarnings).containsExactly(IMAGE_MISSING_SAVE_AS_DRAFT)
        }
        assertThat(downloadRetryFlags).containsExactly(true)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors.map { (row, warning) -> row to warning.columnIdentifier }).containsExactly(
            productRow to PRODUCT_IMAGES.name,
            optionRow to OPTION_IMAGE.name,
        )
        assertThat(importLogger.rowWarningErrors.map { (_, warning) -> warning.englishMessage }).containsExactly(
            fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, UNMATCHED_FILE_NAME, UNMATCHED_REASON_KEY),
            fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, BROKEN_URL, FETCH_FAILED_REASON_KEY),
        )
    }

    @Test
    fun `notes a repeated broken product image once and a repeated broken option image on every row`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(MATCHED_FILE_NAME),
            downloadedUrls = downloadedUrls,
            failingUrls = setOf(BROKEN_URL),
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val productImages = listOf(MATCHED_FILE_NAME, UNMATCHED_FILE_NAME)
        val firstRow = fixture.imageRow(productImages = productImages, optionImage = BROKEN_URL)
        val secondRow = fixture.imageRow(productImages = productImages, optionImage = BROKEN_URL).copy(rowNumber = 1)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(firstRow, secondRow), importLogger)

        assertThat(downloadedUrls).containsExactly(BROKEN_URL)
        assertThat(
            importLogger.rowWarningErrors.map { (row, warning) -> Triple(row, warning.columnIdentifier, warning.englishMessage) },
        ).containsExactlyInAnyOrder(
            Triple(
                firstRow,
                PRODUCT_IMAGES.name,
                fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, UNMATCHED_FILE_NAME, UNMATCHED_REASON_KEY),
            ),
            Triple(firstRow, OPTION_IMAGE.name, fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, BROKEN_URL, FETCH_FAILED_REASON_KEY)),
            Triple(secondRow, OPTION_IMAGE.name, fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, BROKEN_URL, FETCH_FAILED_REASON_KEY)),
        )
    }

    @Test
    fun `notes a broken reference under every column that names it regardless of order`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(MATCHED_FILE_NAME),
            downloadedUrls = downloadedUrls,
            failingUrls = setOf(BROKEN_URL),
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val optionOnlyRow = fixture.imageRow(productImages = listOf(MATCHED_FILE_NAME), optionImage = BROKEN_URL)
        val bothColumnsRow = fixture.imageRow(productImages = listOf(BROKEN_URL), optionImage = BROKEN_URL).copy(rowNumber = 1)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(optionOnlyRow, bothColumnsRow), importLogger)

        assertThat(downloadedUrls).containsExactly(BROKEN_URL)
        assertThat(importLogger.rowWarningErrors.map { (row, warning) -> row to warning.columnIdentifier })
            .containsExactlyInAnyOrder(
                optionOnlyRow to OPTION_IMAGE.name,
                bothColumnsRow to PRODUCT_IMAGES.name,
                bothColumnsRow to OPTION_IMAGE.name,
            )
    }

    @Test
    fun `does not persist uploads only named by dropped product images on an edit with a skipped image`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(MATCHED_FILE_NAME, OPTION_FILE_NAME),
            movedKeys = movedKeys,
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val existingProduct = Product(
            token = Token.generate<PRODUCT>().id,
            images = listOf(Image(url = CURRENT_IMAGE_URL, sequence = 0L)),
        )
        val row = fixture.imageRow(productImages = listOf(UNMATCHED_FILE_NAME), existingProduct = existingProduct)
        val siblingRow = fixture.imageRow(
            productImages = listOf(MATCHED_FILE_NAME),
            optionImage = OPTION_FILE_NAME,
            existingProduct = existingProduct,
        ).copy(rowNumber = 1)

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row, siblingRow),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData, siblingRow.productOrOptionData),
            isDraft = false,
            isEdit = true,
            importLogger = importLogger,
            persistImages = true,
        )

        assertThat(result!!.images.keys).containsExactlyInAnyOrder(CURRENT_IMAGE_URL, OPTION_FILE_NAME)
        assertThat(movedKeys).containsExactly(OPTION_FILE_NAME)
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `uses requested draft copy for a skipped image on a row the sheet marks Draft`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(MATCHED_FILE_NAME),
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(
            productImages = listOf(MATCHED_FILE_NAME, UNMATCHED_FILE_NAME),
            status = ProductOrOptionStatus.DRAFT,
        )

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), importLogger)

        assertThat(importLogger.rowWarningErrors.single().second.englishMessage).isEqualTo(
            fixture.skippedNote(REQUESTED_IMAGE_SKIPPED, UNMATCHED_FILE_NAME, UNMATCHED_REASON_KEY),
        )
    }

    @Test
    fun `keeps the current product images on every row without drafting an edit with a skipped image`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(MATCHED_FILE_NAME),
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val currentImage = Image(url = CURRENT_IMAGE_URL, sequence = 0L)
        val existingProduct = Product(token = Token.generate<PRODUCT>().id, images = listOf(currentImage))
        val row = fixture.imageRow(productImages = listOf(UNMATCHED_FILE_NAME), existingProduct = existingProduct)
        val siblingRow = fixture.imageRow(productImages = listOf(MATCHED_FILE_NAME), existingProduct = existingProduct)
            .copy(rowNumber = 1)

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row, siblingRow),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData, siblingRow.productOrOptionData),
            isDraft = false,
            isEdit = true,
            importLogger = importLogger,
            persistImages = false,
        )

        with(result!!) {
            assertThat(images).containsEntry(CURRENT_IMAGE_URL, currentImage)
            assertThat(processingWarnings).isEmpty()
        }
        assertThat(listOf(row, siblingRow).map { it.productOrOptionData.productImages }).containsOnly(
            listOf(CURRENT_IMAGE_URL),
        )
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors.single().second.englishMessage).isEqualTo(
            fixture.skippedNote(EDIT_IMAGE_SKIPPED, UNMATCHED_FILE_NAME, UNMATCHED_REASON_KEY),
        )
    }

    @Test
    fun `records the match path of each distinct image reference`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(MATCHED_FILE_NAME, OPTION_FILE_NAME),
            coreImprovementsEnabled = true,
        )
        val existingProduct = Product(
            token = Token.generate<PRODUCT>().id,
            images = listOf(Image(url = CURRENT_IMAGE_URL, sequence = 0L)),
        )
        val productImages = listOf(CURRENT_IMAGE_URL, MATCHED_FILE_NAME, "variant", UNMATCHED_FILE_NAME)
        val rows = listOf(
            fixture.imageRow(productImages = productImages, existingProduct = existingProduct),
            fixture.imageRow(productImages = productImages, existingProduct = existingProduct).copy(rowNumber = 1),
        )

        matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = rows,
            importRunToken = importRunToken,
            productOrOptionDataList = rows.map { it.productOrOptionData },
            isDraft = false,
            isEdit = false,
            importLogger = RecordingImportLogger(),
            persistImages = false,
        )

        fixture.assertMatchCount(Path.REUSED, coreImprovements = true, dryRun = true, count = 1)
        fixture.assertMatchCount(Path.EXACT_NAME, coreImprovements = true, dryRun = true, count = 1)
        fixture.assertMatchCount(Path.NAME_WITHOUT_EXTENSION, coreImprovements = true, dryRun = true, count = 1)
        fixture.assertMatchCount(Path.UNMATCHED, coreImprovements = true, dryRun = true, count = 1)
    }

    @Test
    fun `records a product name match only as the product name path`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("test_product.jpg"),
            matchImagesByProductName = true,
        )
        val row = fixture.imageRow(productImages = listOf())

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(result!!.images.keys).containsExactly("test_product.jpg")
        fixture.assertMatchCount(Path.PRODUCT_NAME, coreImprovements = false, dryRun = false, count = 1)
        fixture.matchMetric(Path.EXACT_NAME, coreImprovements = false, dryRun = false).recordedNoMetrics()
    }

    @Test
    fun `records download outcomes by host class and failure reason`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            failingUrls = setOf(BROKEN_URL),
            throwingUrls = mapOf(TIMED_OUT_URL to SocketTimeoutException()),
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(DROPBOX_URL, BROKEN_URL, TIMED_OUT_URL))

        matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = false,
        )

        fixture.downloadMetric(Outcome.SUCCEEDED, reason = null, hostClass = HostClass.DROPBOX).hasCountOf(1)
        fixture.downloadMetric(Outcome.FAILED, BulkImageFailureReason.HTTP_4XX, HostClass.OTHER).hasCountOf(1)
        fixture.downloadMetric(Outcome.FAILED, BulkImageFailureReason.TIMEOUT, HostClass.OTHER).hasCountOf(1)
        fixture.assertMatchCount(Path.DOWNLOADED, coreImprovements = true, dryRun = true, count = 1)
        fixture.assertMatchCount(Path.UNMATCHED, coreImprovements = true, dryRun = true, count = 2)
        assertThat(importLogger.rowWarningErrors.map { (_, warning) -> warning.englishMessage }).containsExactly(
            fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, BROKEN_URL, FETCH_FAILED_REASON_KEY),
            fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, TIMED_OUT_URL, FETCH_FAILED_REASON_KEY),
        )
    }

    @Test
    fun `records a persisted download as downloaded outside a dry run`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val uploadedImageCount = mutableListOf<ByteArray>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            uploadedImageCount = uploadedImageCount,
        )
        val row = fixture.imageRow(productImages = listOf(DROPBOX_URL))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(result!!.images.keys).containsExactly(DROPBOX_URL)
        assertThat(uploadedImageCount).hasSize(1)
        fixture.assertMatchCount(Path.DOWNLOADED, coreImprovements = false, dryRun = false, count = 1)
        fixture.downloadMetric(
            outcome = Outcome.SUCCEEDED,
            reason = null,
            hostClass = HostClass.DROPBOX,
            coreImprovements = false,
            dryRun = false,
        ).hasCountOf(1)
    }

    @Test
    fun `records a repeated failing url once while downloading it on every row when the setting is off`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            downloadedUrls = downloadedUrls,
            failingUrls = setOf(BROKEN_URL),
        )
        val firstRow = fixture.imageRow(productImages = listOf(BROKEN_URL))
        val secondRow = fixture.imageRow(productImages = listOf(BROKEN_URL)).copy(rowNumber = 1)

        val result = fixture.reconcileNewProduct(
            matcher,
            brandToken,
            importRunToken,
            listOf(firstRow, secondRow),
            RecordingImportLogger(),
        )

        assertThat(result).isNull()
        assertThat(downloadedUrls).containsExactly(BROKEN_URL, BROKEN_URL)
        fixture.downloadMetric(
            outcome = Outcome.FAILED,
            reason = BulkImageFailureReason.HTTP_4XX,
            hostClass = HostClass.OTHER,
            coreImprovements = false,
            dryRun = false,
        ).hasCountOf(1)
        fixture.assertMatchCount(Path.UNMATCHED, coreImprovements = false, dryRun = false, count = 1)
    }

    @Test
    fun `records a repeated failing url once and downloads it once when the setting is on`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            downloadedUrls = downloadedUrls,
            failingUrls = setOf(BROKEN_URL),
            coreImprovementsEnabled = true,
        )
        val firstRow = fixture.imageRow(productImages = listOf(BROKEN_URL))
        val secondRow = fixture.imageRow(productImages = listOf(BROKEN_URL)).copy(rowNumber = 1)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(firstRow, secondRow), RecordingImportLogger())

        assertThat(downloadedUrls).containsExactly(BROKEN_URL)
        fixture.downloadMetric(
            outcome = Outcome.FAILED,
            reason = BulkImageFailureReason.HTTP_4XX,
            hostClass = HostClass.OTHER,
            coreImprovements = true,
            dryRun = false,
        ).hasCountOf(1)
        fixture.assertMatchCount(Path.UNMATCHED, coreImprovements = true, dryRun = false, count = 1)
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `logs one summary of the recorded download failures per call`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            failingUrls = setOf(BROKEN_URL),
            throwingUrls = mapOf(TIMED_OUT_URL to SocketTimeoutException()),
        )
        val firstRow = fixture.imageRow(productImages = listOf(BROKEN_URL, TIMED_OUT_URL))
        val secondRow = fixture.imageRow(productImages = listOf(BROKEN_URL)).copy(rowNumber = 1)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(firstRow, secondRow), RecordingImportLogger())

        val summaries = TestInfoAppender.takeLastEntriesContaining { it.message == DOWNLOAD_FAILURE_SUMMARY_MESSAGE }
        assertThat(summaries.single().metadata).containsAllEntriesOf(
            mapOf(
                "bulk-product-import-run-token" to importRunToken.id,
                "failure-count" to 2,
                "failures-by-reason" to mapOf(
                    BulkImageFailureReason.HTTP_4XX.name to 1,
                    BulkImageFailureReason.TIMEOUT.name to 1,
                ),
                "failures-by-http-status" to mapOf("404" to 1),
            ),
        )
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `does not log a download failure summary when no download fails`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
        )
        val row = fixture.imageRow(productImages = listOf(DROPBOX_URL))

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(TestInfoAppender.takeLastEntriesContaining { it.message == DOWNLOAD_FAILURE_SUMMARY_MESSAGE }).isEmpty()
    }

    @Test
    fun `records the validation reason when a downloaded image fails validation`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            dimensionValidationFailure = BulkImageFailureReason.TOO_LARGE_PIXELS,
        )
        val row = fixture.imageRow(productImages = listOf(ETSY_URL))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(result).isNull()
        fixture.downloadMetric(
            outcome = Outcome.FAILED,
            reason = BulkImageFailureReason.TOO_LARGE_PIXELS,
            hostClass = HostClass.ETSY_CDN,
            coreImprovements = false,
            dryRun = false,
        ).hasCountOf(1)
    }

    @Test
    fun `passes the GET fallback and share link rewrite flags from the LLM bulk upload setting with the core setting off`() {
        val flags = recordDownloaderFlags(coreImprovementsEnabled = false, llmBulkUploadEnabled = true)

        with(flags) {
            assertThat(downloadRetry).containsExactly(false)
            assertThat(headRejectionGet).containsExactly(true)
            assertThat(shareLinkRewrite).containsExactly(true)
        }
    }

    @Test
    fun `does not pass the GET fallback or share link rewrite flags when the LLM bulk upload setting is off and the core setting is on`() {
        val flags = recordDownloaderFlags(coreImprovementsEnabled = true, llmBulkUploadEnabled = false)

        with(flags) {
            assertThat(downloadRetry).containsExactly(true)
            assertThat(headRejectionGet).containsExactly(false)
            assertThat(shareLinkRewrite).containsExactly(false)
        }
    }

    @Test
    fun `downloads a rewritten drive link and skips a folder link without a request when the LLM bulk upload setting is on`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = buildMatcherForImageDownloads(brandToken, importRunToken)
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(DRIVE_FILE_URL, DRIVE_FOLDER_URL))

        val result = dryRunReconcile(matcher, brandToken, importRunToken, row, importLogger)

        assertThat(result!!.images.keys).containsExactly(DRIVE_FILE_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.url.toString() }).containsOnly(DRIVE_DOWNLOAD_URL)
        assertThat(importLogger.rowWarningErrors.map { (_, warning) -> warning.englishMessage }).containsExactly(
            fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, DRIVE_FOLDER_URL, FOLDER_REASON_KEY),
        )
    }

    @Test
    fun `keeps proxy URLs as the image key and skipped reference after trying their inner URLs`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = buildMatcherForImageDownloads(brandToken, importRunToken)
        val workingProxy = "https://wsrv.nl/?url=$DOWNLOADED_IMAGE_URL"
        val brokenProxy = "https://images.weserv.nl/?url=$BROKEN_URL"
        okHttpClientConfiguration.returnResponseForUrl(workingProxy, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.returnResponseForUrl(brokenProxy, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.returnResponseForUrl(DOWNLOADED_IMAGE_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)
        okHttpClientConfiguration.returnResponseForUrl(BROKEN_URL, "", HttpURLConnection.HTTP_GONE)
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(workingProxy, brokenProxy))

        val result = dryRunReconcile(matcher, brandToken, importRunToken, row, importLogger)

        assertThat(result!!.images.keys).containsExactly(workingProxy)
        val reason = stringTranslator.getError(
            "xlsx_bulk_uploader.error.image_url_proxy_fallback_bad_response",
            mapOf("host" to "cdn.example.com", "status" to "410 Gone"),
        ).englishMessage
        assertThat(importLogger.rowWarningErrors.map { (_, warning) -> warning.englishMessage }).containsExactly(
            stringTranslator.get(CONVERSION_IMAGE_SKIPPED, mapOf("image" to brokenProxy, "reason" to reason)),
        )
    }

    @Test
    fun `downloads a rewritten drive link when the LLM bulk upload setting is on and the core setting is off`() {
        assertThat(requestedDriveUrls(coreImprovementsEnabled = false, llmBulkUploadEnabled = true))
            .containsOnly(DRIVE_DOWNLOAD_URL)
    }

    @Test
    fun `requests a drive link as written when the LLM bulk upload setting is off`() {
        assertThat(requestedDriveUrls(coreImprovementsEnabled = false, llmBulkUploadEnabled = false))
            .containsOnly(DRIVE_FILE_URL)
    }

    @Test
    fun `requests a drive link as written when the LLM bulk upload setting is off and the core setting is on`() {
        assertThat(requestedDriveUrls(coreImprovementsEnabled = true, llmBulkUploadEnabled = false))
            .containsOnly(DRIVE_FILE_URL)
    }

    @Test
    fun `tries the GET when HEAD is forbidden and the LLM bulk upload setting is on with the core setting off`() {
        val result = reconcileHeadForbiddenImage(coreImprovementsEnabled = false, llmBulkUploadEnabled = true)

        assertThat(result!!.images.keys).containsExactly(HEAD_FORBIDDEN_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "GET")
    }

    @Test
    fun `does not try the GET when HEAD is forbidden and the LLM bulk upload setting is off with the core setting on`() {
        val result = reconcileHeadForbiddenImage(coreImprovementsEnabled = true, llmBulkUploadEnabled = false)

        assertThat(result!!.images).isEmpty()
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD")
    }

    @Test
    fun `tries the GET when HEAD is forbidden and both the LLM bulk upload and core settings are on`() {
        val result = reconcileHeadForbiddenImage(coreImprovementsEnabled = true, llmBulkUploadEnabled = true)

        assertThat(result!!.images.keys).containsExactly(HEAD_FORBIDDEN_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "GET")
    }

    @Test
    fun `does not try the GET when HEAD is forbidden and both the LLM bulk upload and core settings are off`() {
        val result = reconcileHeadForbiddenImage(coreImprovementsEnabled = false, llmBulkUploadEnabled = false)

        assertThat(result).isNull()
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD")
    }

    @Test
    fun `keeps a downloaded image one byte under the 10 MB limit when the LLM bulk upload setting is off`() {
        assertDownloadKept(DEFAULT_MAX_IMAGE_SIZE_MB * BYTES_PER_MB - 1, llmBulkUploadEnabled = false)
    }

    @Test
    fun `rejects a downloaded image of exactly 10 MB as too large when the LLM bulk upload setting is off`() {
        assertDownloadRejectedAsTooLarge(DEFAULT_MAX_IMAGE_SIZE_MB * BYTES_PER_MB, llmBulkUploadEnabled = false)
    }

    @Test
    fun `rejects a downloaded image one byte over 10 MB as too large when the LLM bulk upload setting is off`() {
        assertDownloadRejectedAsTooLarge(DEFAULT_MAX_IMAGE_SIZE_MB * BYTES_PER_MB + 1, llmBulkUploadEnabled = false)
    }

    @Test
    fun `rejects a downloaded image much larger than 10 MB as too large when the LLM bulk upload setting is off`() {
        assertDownloadRejectedAsTooLarge(
            DEFAULT_MAX_IMAGE_SIZE_MB * BYTES_PER_MB * MUCH_LARGER_BODY_MULTIPLIER,
            llmBulkUploadEnabled = false,
        )
    }

    @Test
    fun `rejects a downloaded image between 10 MB and 50 MB as too large naming 10 MB when the LLM bulk upload setting is off`() {
        assertDownloadRejectedAsTooLarge(BETWEEN_LIMITS_IMAGE_SIZE_MB * BYTES_PER_MB, llmBulkUploadEnabled = false)
    }

    @Test
    fun `keeps a downloaded image between 10 MB and 50 MB when the LLM bulk upload setting is on`() {
        assertDownloadKept(BETWEEN_LIMITS_IMAGE_SIZE_MB * BYTES_PER_MB, llmBulkUploadEnabled = true)
    }

    @Test
    fun `keeps a downloaded image one byte under the 50 MB limit when the LLM bulk upload setting is on`() {
        assertDownloadKept(LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB * BYTES_PER_MB - 1, llmBulkUploadEnabled = true)
    }

    @Test
    fun `rejects a downloaded image of exactly 50 MB as too large naming 50 MB when the LLM bulk upload setting is on`() {
        assertDownloadRejectedAsTooLarge(LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB * BYTES_PER_MB, llmBulkUploadEnabled = true)
    }

    @Test
    fun `rejects a downloaded image declaring one byte over 50 MB as too large naming 50 MB when the LLM bulk upload setting is on`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val declaredLength = LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB * BYTES_PER_MB + 1L
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            llmBulkUploadAndActionsEnabled = true,
            bulkImportImageDownloader = realBulkImportImageDownloader(DeclaredLengthImageInterceptor(declaredLength)),
            bulkProductImageValidator = realBulkProductImageValidator,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(DOWNLOADED_IMAGE_URL))

        dryRunReconcile(matcher, brandToken, importRunToken, row, importLogger)

        val tooLargeReason = stringTranslator.getError(TOO_LARGE_REASON_KEY, LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB).englishMessage
        assertThat(importLogger.rowErrors.single().second.englishMessage).contains(tooLargeReason)
    }

    @Test
    fun `retries a timed out download once and keeps the image when the LLM bulk upload setting is on`() {
        listOf(false, true).forEach { coreImprovementsEnabled ->
            val responses = TimingOutImageInterceptor(timeouts = 1)

            val importLogger = reconcileTimingOutImage(responses, coreImprovementsEnabled, llmBulkUploadEnabled = true)

            assertThat(importLogger.rowErrors).isEmpty()
            assertThat(importLogger.rowWarningErrors).isEmpty()
            assertThat(responses.requestMethods).containsExactly("HEAD", "HEAD", "GET")
            fixture.downloadMetric(
                outcome = Outcome.SUCCEEDED,
                reason = null,
                hostClass = HostClass.OTHER,
                coreImprovements = coreImprovementsEnabled,
                dryRun = true,
            ).hasCountOf(1)
        }
    }

    @Test
    fun `fails a download that times out twice after exactly two attempts when the LLM bulk upload setting is on`() {
        assertTimedOutDownloadFails(timeouts = 2, llmBulkUploadEnabled = true, expectedRequestCount = 2)
    }

    @Test
    fun `fails a timed out download after one attempt when the LLM bulk upload setting is off`() {
        assertTimedOutDownloadFails(timeouts = 1, llmBulkUploadEnabled = false, expectedRequestCount = 1)
    }

    @Test
    fun `asks for a JPG or PNG when a linked image has an unsupported format and the LLM bulk upload setting is off`() {
        assertThat(unsupportedLinkedImageError(llmBulkUploadEnabled = false))
            .contains(stringTranslator.getError(UNSUPPORTED_REASON_KEY).englishMessage)
    }

    @Test
    fun `asks for a JPG, PNG or WebP when a linked image has an unsupported format and the LLM bulk upload setting is on`() {
        assertThat(unsupportedLinkedImageError(llmBulkUploadEnabled = true))
            .contains(stringTranslator.getError(UNSUPPORTED_WITH_WEBP_REASON_KEY).englishMessage)
    }

    private fun unsupportedLinkedImageError(llmBulkUploadEnabled: Boolean): String {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            llmBulkUploadAndActionsEnabled = llmBulkUploadEnabled,
            bulkProductImageValidator = realBulkProductImageValidator,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(DOWNLOADED_IMAGE_URL))

        dryRunReconcile(matcher, brandToken, importRunToken, row, importLogger)

        return importLogger.rowErrors.single().second.englishMessage
    }

    private fun dryRunReconcile(
        matcher: BulkImportImageMatcher,
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        row: ProductOrOptionDataRow,
        importLogger: RecordingImportLogger,
    ): ReconciledImages? {
        return matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = false,
        )
    }

    private fun recordDownloaderFlags(coreImprovementsEnabled: Boolean, llmBulkUploadEnabled: Boolean): DownloaderFlags {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val flags = DownloaderFlags()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            downloadRetryFlags = flags.downloadRetry,
            headRejectionGetFlags = flags.headRejectionGet,
            shareLinkRewriteFlags = flags.shareLinkRewrite,
            coreImprovementsEnabled = coreImprovementsEnabled,
            llmBulkUploadAndActionsEnabled = llmBulkUploadEnabled,
        )
        val row = fixture.imageRow(productImages = listOf(DOWNLOADED_IMAGE_URL))

        dryRunReconcile(matcher, brandToken, importRunToken, row, RecordingImportLogger())
        return flags
    }

    private fun requestedDriveUrls(coreImprovementsEnabled: Boolean, llmBulkUploadEnabled: Boolean): List<String> {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = buildMatcherForImageDownloads(brandToken, importRunToken, coreImprovementsEnabled, llmBulkUploadEnabled)
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_FILE_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)
        val row = fixture.imageRow(productImages = listOf(DRIVE_FILE_URL))

        dryRunReconcile(matcher, brandToken, importRunToken, row, RecordingImportLogger())
        return okHttpClientConfiguration.requests.map { it.url.toString() }
    }

    private fun reconcileHeadForbiddenImage(
        coreImprovementsEnabled: Boolean,
        llmBulkUploadEnabled: Boolean,
    ): ReconciledImages? {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = buildMatcherForImageDownloads(brandToken, importRunToken, coreImprovementsEnabled, llmBulkUploadEnabled)
        okHttpClientConfiguration.returnResponseForUrl(HEAD_FORBIDDEN_URL, "", HttpURLConnection.HTTP_FORBIDDEN, method = "HEAD")
        okHttpClientConfiguration.returnResponseForUrl(HEAD_FORBIDDEN_URL, SMALL_GIF, HttpURLConnection.HTTP_OK, method = "GET")
        val row = fixture.imageRow(productImages = listOf(HEAD_FORBIDDEN_URL))

        return dryRunReconcile(matcher, brandToken, importRunToken, row, RecordingImportLogger())
    }

    private fun assertDownloadKept(imageSizeInBytes: Int, llmBulkUploadEnabled: Boolean) {
        listOf(false, true).forEach { coreImprovementsEnabled ->
            val importLogger = reconcileDownloadedImage(imageSizeInBytes, coreImprovementsEnabled, llmBulkUploadEnabled)

            assertThat(importLogger.rowErrors).isEmpty()
            assertThat(importLogger.rowWarningErrors).isEmpty()
        }
    }

    private fun assertDownloadRejectedAsTooLarge(imageSizeInBytes: Int, llmBulkUploadEnabled: Boolean) {
        val maxImageSizeMb = if (llmBulkUploadEnabled) LLM_BULK_UPLOAD_MAX_IMAGE_SIZE_MB else DEFAULT_MAX_IMAGE_SIZE_MB
        val tooLargeReason = stringTranslator.getError(TOO_LARGE_REASON_KEY, maxImageSizeMb).englishMessage
        listOf(false, true).forEach { coreImprovementsEnabled ->
            val importLogger = reconcileDownloadedImage(imageSizeInBytes, coreImprovementsEnabled, llmBulkUploadEnabled)

            if (coreImprovementsEnabled) {
                assertThat(importLogger.rowWarningErrors.map { (_, warning) -> warning.englishMessage }).containsExactly(
                    stringTranslator.get(CONVERSION_IMAGE_SKIPPED, mapOf("image" to DOWNLOADED_IMAGE_URL, "reason" to tooLargeReason)),
                )
            } else {
                assertThat(importLogger.rowErrors.single().second.englishMessage).contains(tooLargeReason)
            }
        }
    }

    private fun reconcileDownloadedImage(
        imageSizeInBytes: Int,
        coreImprovementsEnabled: Boolean,
        llmBulkUploadEnabled: Boolean,
    ): RecordingImportLogger {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = buildMatcherForImageDownloads(brandToken, importRunToken, coreImprovementsEnabled, llmBulkUploadEnabled)
        val imageBody = ONE_PIXEL_GIF_HEADER.copyOf(imageSizeInBytes)
        okHttpClientConfiguration.returnResponseForUrl(DOWNLOADED_IMAGE_URL, imageBody, HttpURLConnection.HTTP_OK)
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(DOWNLOADED_IMAGE_URL))

        dryRunReconcile(matcher, brandToken, importRunToken, row, importLogger)
        return importLogger
    }

    private fun assertTimedOutDownloadFails(timeouts: Int, llmBulkUploadEnabled: Boolean, expectedRequestCount: Int) {
        listOf(false, true).forEach { coreImprovementsEnabled ->
            val responses = TimingOutImageInterceptor(timeouts)

            val importLogger = reconcileTimingOutImage(responses, coreImprovementsEnabled, llmBulkUploadEnabled)

            if (coreImprovementsEnabled) {
                assertThat(importLogger.rowWarningErrors.map { (_, warning) -> warning.englishMessage }).containsExactly(
                    fixture.skippedNote(CONVERSION_IMAGE_SKIPPED, TIMED_OUT_URL, FETCH_FAILED_REASON_KEY),
                )
            } else {
                assertThat(importLogger.rowErrors.single().second.englishMessage)
                    .contains(stringTranslator.getError(FETCH_FAILED_REASON_KEY).englishMessage)
            }
            assertThat(responses.requestCount).isEqualTo(expectedRequestCount)
            fixture.downloadMetric(
                outcome = Outcome.FAILED,
                reason = BulkImageFailureReason.TIMEOUT,
                hostClass = HostClass.OTHER,
                coreImprovements = coreImprovementsEnabled,
                dryRun = true,
            ).hasCountOf(1)
        }
    }

    private fun reconcileTimingOutImage(
        responses: TimingOutImageInterceptor,
        coreImprovementsEnabled: Boolean,
        llmBulkUploadEnabled: Boolean,
    ): RecordingImportLogger {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = buildMatcherForImageDownloads(brandToken, importRunToken, coreImprovementsEnabled, llmBulkUploadEnabled, responses)
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf(TIMED_OUT_URL))

        dryRunReconcile(matcher, brandToken, importRunToken, row, importLogger)
        return importLogger
    }

    private fun buildMatcherForImageDownloads(
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        coreImprovementsEnabled: Boolean = true,
        llmBulkUploadEnabled: Boolean = true,
        servingInterceptor: Interceptor? = null,
    ): BulkImportImageMatcher {
        return fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            coreImprovementsEnabled = coreImprovementsEnabled,
            llmBulkUploadAndActionsEnabled = llmBulkUploadEnabled,
            bulkImportImageDownloader = realBulkImportImageDownloader(servingInterceptor),
            bulkProductImageValidator = realBulkProductImageValidator,
        )
    }

    private fun realBulkImportImageDownloader(servingInterceptor: Interceptor? = null): BulkImportImageDownloader {
        return BulkImportImageDownloader(
            okHttpClientProvider = {
                okHttpClientConfiguration.getOkHttpClientBuilder()
                    .apply { servingInterceptor?.let { interceptors().add(0, it) } }
                    .build()
            },
            stringTranslator = stringTranslator,
            resilience = resilience,
            bulkProductImageValidator = realBulkProductImageValidator,
            settings = realSettings,
            retryAfterRecorder = retryAfterRecorder,
            timeoutRetryWait = SHORT_TIMEOUT_RETRY_WAIT,
        )
    }
}

private class DownloaderFlags(
    val downloadRetry: MutableList<Boolean> = mutableListOf(),
    val headRejectionGet: MutableList<Boolean> = mutableListOf(),
    val shareLinkRewrite: MutableList<Boolean> = mutableListOf(),
)

private class DeclaredLengthImageInterceptor(private val declaredLength: Long) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val body = if (chain.request().method == "GET") DeclaredLengthBody(declaredLength) else ByteArray(0).toResponseBody()
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(HttpURLConnection.HTTP_OK)
            .message("")
            .body(body)
            .build()
    }
}

private class TimingOutImageInterceptor(private var timeouts: Int) : Interceptor {
    val requestMethods = mutableListOf<String>()

    val requestCount: Int
        get() = requestMethods.size

    override fun intercept(chain: Interceptor.Chain): Response {
        requestMethods += chain.request().method
        if (timeouts > 0) {
            timeouts--
            throw SocketTimeoutException("timeout")
        }
        val body = if (chain.request().method == "GET") SMALL_GIF else ByteArray(0)
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(HttpURLConnection.HTTP_OK)
            .message("")
            .body(body.toResponseBody())
            .build()
    }
}

private class DeclaredLengthBody(private val declaredLength: Long) : ResponseBody() {
    private val source = Buffer().write(SMALL_GIF)

    override fun contentType(): MediaType? = null

    override fun contentLength(): Long = declaredLength

    override fun source(): BufferedSource = source
}
