package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric.Path
import com.faire.catalogs.bulk_products.service.BulkImportSkippedImageNotes.EDIT_IMAGE_SKIPPED
import com.faire.catalogs.bulk_products.service.key
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private const val MATCHED_FILE_NAME = "photo.jpg"
private const val UNMATCHED_FILE_NAME = "missing.jpg"
private const val CURRENT_IMAGE_URL = "https://cdn.example.com/current.jpg"
private const val UNMATCHED_REASON_KEY = "xlsx_bulk_uploader.error.failed_to_match_image_file_name"
private const val SPACED_FILE_NAME = "Blue Mug.jpg"
private const val SPACED_FILE_KEY = "blue_mug.jpg"
private const val PRODUCT_NAME_FILE_KEY = "test_product.jpg"
private const val SECOND_CURRENT_IMAGE_URL = "https://cdn.example.com/current-2.jpg"
private const val EXTENSIONLESS_URL = "https://drive.google.com/file/d/abc/view"
private const val COMMA_PATH_URL = "https://res.example.com/demo/image/upload/w_500,h_500/sample.jpg"
private const val IMAGE_REQUIRED_ERROR_KEY = "xlsx_bulk_uploader.error.image_required_for_active_products"

private val SPACED_FILE_COLUMN_PIECES = listOf("Blue", "Mug.jpg")
private val PLACEHOLDERS = listOf("-", "#N/A", "N/A", "none", "0", "1")

private object BulkImportImageMatcherCellSplittingTestModule : KAbstractModule() {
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
internal class BulkImportImageMatcherCellSplittingTest {
    @MiskTestModule
    private val module = BulkImportImageMatcherCellSplittingTestModule

    @Inject
    private lateinit var fixture: BulkImportImageMatcherTestFixture

    @Test
    fun `matches an uploaded file name with a space in it in a dry run`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(SPACED_FILE_KEY),
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = SPACED_FILE_COLUMN_PIECES)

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

        assertThat(result!!.images).containsExactly(
            entry(SPACED_FILE_NAME, Image(url = SPACED_FILE_NAME, sequence = 0L)),
        )
        assertThat(row.productOrOptionData.productImages).containsExactly(SPACED_FILE_NAME)
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `moves an uploaded file name with a space in it into the image bucket on commit`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(SPACED_FILE_KEY),
            movedKeys = movedKeys,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = SPACED_FILE_COLUMN_PIECES)

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), importLogger)

        assertThat(result!!.images.keys).containsExactly(SPACED_FILE_NAME)
        assertThat(movedKeys).containsExactly(SPACED_FILE_KEY)
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `downloads urls joined by commas, semicolons and newlines as separate images`() {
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
        val urls = (1..7).map { "https://cdn.example.com/$it.jpg" }
        val rows = listOf(
            listOf("${urls[0]},${urls[1]}"),
            listOf("${urls[2]};", urls[3]),
            listOf("${urls[4]}\n${urls[5]}"),
            listOf("${urls[6]},"),
        ).mapIndexed { index, productImages -> fixture.imageRow(productImages = productImages).copy(rowNumber = index) }

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = rows,
            importRunToken = importRunToken,
            productOrOptionDataList = rows.map { it.productOrOptionData },
            isDraft = false,
            isEdit = false,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(downloadedUrls).containsExactlyElementsOf(urls)
        assertThat(result!!.images.keys).containsExactlyInAnyOrderElementsOf(urls)
        assertThat(rows.map { it.productOrOptionData.productImages }).containsExactly(
            listOf(urls[0], urls[1]),
            listOf(urls[2], urls[3]),
            listOf(urls[4], urls[5]),
            listOf(urls[6]),
        )
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `reads spreadsheet placeholders as a blank cell`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(PRODUCT_NAME_FILE_KEY),
            matchImagesByProductName = true,
        )
        val importLogger = RecordingImportLogger()
        val rows = PLACEHOLDERS.mapIndexed { index, placeholder ->
            fixture.imageRow(productImages = listOf(placeholder)).copy(rowNumber = index)
        }

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, rows, importLogger)

        assertThat(result!!.images.keys).containsExactly(PRODUCT_NAME_FILE_KEY)
        assertThat(rows.map { it.productOrOptionData.productImages }).containsOnly(listOf(PRODUCT_NAME_FILE_KEY))
        assertThat(importLogger.rowErrors).isEmpty()
        fixture.matchMetric(Path.UNMATCHED, coreImprovements = false, dryRun = false).recordedNoMetrics()
    }

    @Test
    fun `matches a bare 1 when a file named 1 was uploaded`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("1.jpg"),
        )
        val row = fixture.imageRow(productImages = listOf("1"))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(result!!.images.keys).containsExactly("1")
    }

    @Test
    fun `still matches a file name written without its extension`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("img_001.jpg"),
        )
        val row = fixture.imageRow(productImages = listOf("IMG_001"))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(result!!.images.keys).containsExactly("IMG_001")
        fixture.assertMatchCount(Path.NAME_WITHOUT_EXTENSION, coreImprovements = false, dryRun = false, count = 1)
    }

    @Test
    fun `keeps the column's file names when no files were uploaded`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            coreImprovementsEnabled = true,
        )
        val productImages = listOf("IMG_001.jpg", "IMG_002", "Blue", "Mug.jpg")
        val row = fixture.imageRow(productImages = productImages)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(row.productOrOptionData.productImages).containsExactlyElementsOf(productImages)
    }

    @Test
    fun `keeps the column's pieces for a cell with more than 1000 separators`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            coreImprovementsEnabled = true,
        )
        val productImages = listOf("first.jpg,second.jpg") + (1..1001).map { "image$it.jpg" }
        val row = fixture.imageRow(productImages = productImages)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(row.productOrOptionData.productImages).containsExactlyElementsOf(productImages)
    }

    @Test
    fun `keeps the current product images on an edit when a split reference is skipped`() {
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
        val row = fixture.imageRow(
            productImages = listOf("$MATCHED_FILE_NAME,$UNMATCHED_FILE_NAME"),
            existingProduct = existingProduct,
        )

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = true,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(result!!.images).containsEntry(CURRENT_IMAGE_URL, currentImage)
        assertThat(row.productOrOptionData.productImages).containsExactly(CURRENT_IMAGE_URL)
        assertThat(importLogger.rowWarningErrors.single().second.englishMessage).isEqualTo(
            fixture.skippedNote(EDIT_IMAGE_SKIPPED, UNMATCHED_FILE_NAME, UNMATCHED_REASON_KEY),
        )
    }

    @Test
    fun `records a file name with a space in it as one exact name match`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(SPACED_FILE_KEY),
        )
        val row = fixture.imageRow(productImages = SPACED_FILE_COLUMN_PIECES)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        fixture.assertMatchCount(Path.EXACT_NAME, coreImprovements = false, dryRun = false, count = 1)
        fixture.matchMetric(Path.UNMATCHED, coreImprovements = false, dryRun = false).recordedNoMetrics()
    }

    @Test
    fun `attaches uploaded file names written after a space following a url without an extension`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("img_1.jpg", "img_2.jpg"),
            movedKeys = movedKeys,
            downloadedUrls = downloadedUrls,
        )
        val row = fixture.imageRow(productImages = listOf(EXTENSIONLESS_URL, "IMG_1.jpg", "IMG_2.jpg"))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(result!!.images.keys).containsExactlyInAnyOrder(EXTENSIONLESS_URL, "IMG_1.jpg", "IMG_2.jpg")
        assertThat(movedKeys).containsExactly("img_1.jpg", "img_2.jpg")
        assertThat(downloadedUrls).containsExactly(EXTENSIONLESS_URL)
    }

    @Test
    fun `keeps a placeholder cell on an edit instead of reading it as blank`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
        )
        val importLogger = RecordingImportLogger()
        val existingProduct = Product(
            token = Token.generate<PRODUCT>().id,
            images = listOf(Image(url = CURRENT_IMAGE_URL, sequence = 0L)),
        )
        val row = fixture.imageRow(productImages = listOf("-"), existingProduct = existingProduct)

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = true,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(result).isNull()
        assertThat(row.productOrOptionData.productImages).containsExactly("-")
        assertThat(importLogger.rowErrors).hasSize(1)
    }

    @Test
    fun `keeps the current product images on an edit whose cell is a placeholder when the setting is on`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            coreImprovementsEnabled = true,
        )
        val importLogger = RecordingImportLogger()
        val currentImage = Image(url = CURRENT_IMAGE_URL, sequence = 0L)
        val existingProduct = Product(token = Token.generate<PRODUCT>().id, images = listOf(currentImage))
        val row = fixture.imageRow(productImages = listOf("-"), existingProduct = existingProduct)

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = true,
            importLogger = importLogger,
            persistImages = false,
        )

        assertThat(result!!.images).containsEntry(CURRENT_IMAGE_URL, currentImage)
        assertThat(row.productOrOptionData.productImages).containsExactly(CURRENT_IMAGE_URL)
        assertThat(importLogger.rowWarningErrors).hasSize(1)
    }

    @Test
    fun `reads a placeholder cell on a new product as blank`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf("-"))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), importLogger)

        assertThat(result).isNull()
        assertThat(row.productOrOptionData.productImages).isEmpty()
        assertThat(importLogger.rowErrors.single().second.key).isEqualTo(IMAGE_REQUIRED_ERROR_KEY)
    }

    @Test
    fun `drops a placeholder between space-separated file names`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("img_1.jpg", "img_2.jpg"),
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf("IMG_1.jpg", "-", "IMG_2.jpg"))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), importLogger)

        assertThat(result!!.images.keys).containsExactlyInAnyOrder("IMG_1.jpg", "IMG_2.jpg")
        assertThat(row.productOrOptionData.productImages).containsExactly("IMG_1.jpg", "IMG_2.jpg")
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `attaches an uploaded file name with a dash piece in it`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf("product_-_blue.jpg"),
            movedKeys = movedKeys,
        )
        val importLogger = RecordingImportLogger()
        val row = fixture.imageRow(productImages = listOf("Product", "-", "Blue.jpg"))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), importLogger)

        assertThat(result!!.images.keys).containsExactly("Product - Blue.jpg")
        assertThat(movedKeys).containsExactly("product_-_blue.jpg")
        assertThat(importLogger.rowErrors).isEmpty()
    }

    @Test
    fun `keeps an edit's existing image urls unchanged and in order`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            downloadedUrls = downloadedUrls,
            coreImprovementsEnabled = true,
        )
        val currentImage = Image(url = CURRENT_IMAGE_URL, sequence = 0L)
        val secondCurrentImage = Image(url = SECOND_CURRENT_IMAGE_URL, sequence = 1L)
        val existingProduct = Product(token = Token.generate<PRODUCT>().id, images = listOf(currentImage, secondCurrentImage))
        val row = fixture.imageRow(
            productImages = listOf(SECOND_CURRENT_IMAGE_URL, CURRENT_IMAGE_URL),
            existingProduct = existingProduct,
        )

        val result = matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = true,
            importLogger = RecordingImportLogger(),
            persistImages = false,
        )

        assertThat(row.productOrOptionData.productImages).containsExactly(SECOND_CURRENT_IMAGE_URL, CURRENT_IMAGE_URL)
        assertThat(result!!.images).containsExactlyInAnyOrderEntriesOf(
            mapOf(CURRENT_IMAGE_URL to currentImage, SECOND_CURRENT_IMAGE_URL to secondCurrentImage),
        )
        assertThat(downloadedUrls).isEmpty()
    }

    @Test
    fun `downloads a url with commas in its path as one image`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            downloadedUrls = downloadedUrls,
        )
        val row = fixture.imageRow(productImages = listOf(COMMA_PATH_URL))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(downloadedUrls).containsExactly(COMMA_PATH_URL)
        assertThat(result!!.images.keys).containsExactly(COMMA_PATH_URL)
    }

    @Test
    fun `downloads urls joined by a pipe as separate images`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val downloadedUrls = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            downloadedUrls = downloadedUrls,
        )
        val firstUrl = "https://cdn.example.com/1.jpg"
        val secondUrl = "https://cdn.example.com/2.jpg"
        val row = fixture.imageRow(productImages = listOf("$firstUrl|$secondUrl"))

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(downloadedUrls).containsExactly(firstUrl, secondUrl)
        assertThat(result!!.images.keys).containsExactlyInAnyOrder(firstUrl, secondUrl)
    }

    @Test
    fun `leaves the column's pieces alone when the LLM Bulk Upload and Actions experiment is off`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(SPACED_FILE_KEY),
            llmBulkUploadAndActionsEnabled = false,
        )
        val row = fixture.imageRow(productImages = SPACED_FILE_COLUMN_PIECES)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(row.productOrOptionData.productImages).containsExactlyElementsOf(SPACED_FILE_COLUMN_PIECES)
    }

    @Test
    fun `does not split a cell on pipes when the LLM Bulk Upload and Actions experiment is off`() {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(),
            llmBulkUploadAndActionsEnabled = false,
        )
        val joinedCell = "https://cdn.example.com/1.jpg|https://cdn.example.com/2.jpg"
        val row = fixture.imageRow(productImages = listOf(joinedCell))

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(row.productOrOptionData.productImages).containsExactly(joinedCell)
    }
}
