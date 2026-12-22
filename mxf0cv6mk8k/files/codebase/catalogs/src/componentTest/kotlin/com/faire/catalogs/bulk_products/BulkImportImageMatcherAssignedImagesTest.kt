package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric.Path
import com.faire.catalogs.bulk_products.service.BulkImportSkippedImageNotes.CONVERSION_IMAGE_SKIPPED
import com.faire.catalogs.bulk_products.service.BulkImportSkippedImageNotes.EDIT_IMAGE_SKIPPED
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MATCHED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_MISSING_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.BulkProductsProcessingWarning.IMAGE_SKIPPED_SAVE_AS_DRAFT
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.catalogs.bulk_products.service.key
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

private const val SKU = "BC-01"
private const val SKU_KEY = "bc-01.jpg"
private const val SECOND_SKU_KEY = "bc-01_2.jpg"
private const val THIRD_SKU_KEY = "bc-01_3.jpg"
private const val MIXED_CASE_KEY = "AB1234-Front.JPG"
private const val PLACEHOLDER = "N/A"
private const val MISSING_IMAGE_FILES_ERROR_KEY = "xlsx_bulk_uploader.error.missing_image_files"
private const val PRODUCT_NAME_FILE_KEY = "test_product.jpg"
private const val HERO_FILE_NAME = "hero.jpg"
private const val CURRENT_IMAGE_URL = "https://cdn.example.com/current.jpg"
private const val FIRST_ROW_NUMBER = 4

private object BulkImportImageMatcherAssignedImagesTestModule : KAbstractModule() {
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
internal class BulkImportImageMatcherAssignedImagesTest {
    @MiskTestModule
    private val module = BulkImportImageMatcherAssignedImagesTestModule

    @Inject
    private lateinit var fixture: BulkImportImageMatcherTestFixture

    private val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()

    @Test
    fun `should match an uploaded photo by product name when the job has no assigned list`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(PRODUCT_NAME_FILE_KEY, SKU_KEY), movedKeys)
        val row = newProductRow()

        val result = fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        assertThat(movedKeys).containsExactly(PRODUCT_NAME_FILE_KEY)
        assertThat(result!!.images.keys).containsExactly(PRODUCT_NAME_FILE_KEY)
        fixture.assertMatchCount(Path.PRODUCT_NAME, coreImprovements = false, dryRun = false, count = 1)
    }

    @Test
    fun `should attach exactly the assigned photos without the product-name fallback`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(PRODUCT_NAME_FILE_KEY, SKU_KEY, SECOND_SKU_KEY), movedKeys)
        val row = newProductRow()
        val optionRow = fixture.imageRow(
            productImages = listOf(),
            rowNumber = FIRST_ROW_NUMBER + 1,
            sku = "BC-02",
            option1Name = "Color",
            option1Value = "Blue",
        )

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(row, optionRow),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU"), assignedImage(SECOND_SKU_KEY, "STYLE_CODE")),
        )

        assertThat(movedKeys).containsExactly(SKU_KEY, SECOND_SKU_KEY)
        assertThat(result!!.images.keys).containsExactly(SKU_KEY, SECOND_SKU_KEY)
        assertThat(result.processingWarnings).isEmpty()
        assertThat(row.productOrOptionData.productImages).containsExactly(SKU_KEY, SECOND_SKU_KEY)
        assertThat(optionRow.productOrOptionData.productImages).isEmpty()
        fixture.assertMatchCount(Path.SKU, coreImprovements = false, dryRun = false, count = 1)
        fixture.assertMatchCount(Path.STYLE_CODE, coreImprovements = false, dryRun = false, count = 1)
    }

    @Test
    fun `should attach nothing automatically when the assigned list is empty`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(PRODUCT_NAME_FILE_KEY),
            movedKeys = movedKeys,
            coreImprovementsEnabled = true,
        )

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(),
        )

        assertThat(movedKeys).isEmpty()
        assertThat(result!!.images).isEmpty()
        assertThat(result.processingWarnings).containsExactly(IMAGE_MISSING_SAVE_AS_DRAFT)
    }

    @Test
    fun `should match by product name when the experiment is off at job time`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(PRODUCT_NAME_FILE_KEY, SKU_KEY),
            movedKeys = movedKeys,
            llmBulkUploadAndActionsEnabled = false,
        )

        fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU")),
        )

        assertThat(movedKeys).containsExactly(PRODUCT_NAME_FILE_KEY)
    }

    @Test
    fun `should attach only the product-name photo to an update row with no image names`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(PRODUCT_NAME_FILE_KEY, SKU_KEY), movedKeys)
        val row = updateRow()

        val result = reconcileUpdate(
            matcher = matcher,
            brandToken = brandToken,
            row = row,
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(
                assignedImage(SKU_KEY, "SKU"),
                assignedImage(PRODUCT_NAME_FILE_KEY, AssignedImage.PRODUCT_NAME_MATCHER_NAME),
            ),
        )

        assertThat(movedKeys).containsExactly(PRODUCT_NAME_FILE_KEY)
        assertThat(result!!.images.keys).containsExactly(PRODUCT_NAME_FILE_KEY)
        assertThat(row.productOrOptionData.productImages).containsExactly(PRODUCT_NAME_FILE_KEY)
    }

    @Test
    fun `should drop the assignment of a product that already has image names`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(HERO_FILE_NAME, SKU_KEY, PRODUCT_NAME_FILE_KEY), movedKeys)
        val row = fixture.imageRow(productImages = listOf(HERO_FILE_NAME), rowNumber = FIRST_ROW_NUMBER, sku = SKU)

        fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(row),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(
                assignedImage(SKU_KEY, "SKU"),
                assignedImage(PRODUCT_NAME_FILE_KEY, AssignedImage.PRODUCT_NAME_MATCHER_NAME),
            ),
        )

        assertThat(movedKeys).containsExactly(HERO_FILE_NAME)
        assertThat(row.productOrOptionData.productImages).containsExactly(HERO_FILE_NAME)
    }

    @Test
    fun `should move the assigned photos in list order with the first as the hero`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val movedSequences = mutableListOf<Long>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(SKU_KEY, SECOND_SKU_KEY, THIRD_SKU_KEY),
            movedKeys = movedKeys,
            movedSequences = movedSequences,
        )
        val row = newProductRow()

        fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(row),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(
                assignedImage(SECOND_SKU_KEY, "SKU"),
                assignedImage(THIRD_SKU_KEY, "SKU"),
                assignedImage(SKU_KEY, "SKU"),
            ),
        )

        assertThat(movedKeys).containsExactly(SECOND_SKU_KEY, THIRD_SKU_KEY, SKU_KEY)
        assertThat(movedSequences).containsExactly(0L, 1L, 2L)
        assertThat(row.productOrOptionData.productImages.first()).isEqualTo(SECOND_SKU_KEY)
    }

    @Test
    fun `should map assigned keys to their own urls without moving them on a dry run`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(SKU_KEY, SECOND_SKU_KEY), movedKeys)

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU"), assignedImage(SECOND_SKU_KEY, "SKU")),
            persistImages = false,
        )

        assertThat(movedKeys).isEmpty()
        assertThat(result!!.images).containsExactlyEntriesOf(
            mapOf(
                SKU_KEY to Image(url = SKU_KEY, sequence = 0L),
                SECOND_SKU_KEY to Image(url = SECOND_SKU_KEY, sequence = 1L),
            ),
        )
    }

    @Test
    fun `should move an assigned key that the cached listing does not have`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(), movedKeys)
        val importLogger = RecordingImportLogger()

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = importLogger,
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU")),
        )

        assertThat(movedKeys).containsExactly(SKU_KEY)
        assertThat(result!!.images.keys).containsExactly(SKU_KEY)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors).isEmpty()
    }

    @Test
    fun `should move an assigned key absent from the cached listing with its exact name`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(SKU_KEY), movedKeys)
        val importLogger = RecordingImportLogger()

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = importLogger,
            assignedImages = listOf(assignedImage(MIXED_CASE_KEY, "STYLE_CODE")),
        )

        assertThat(movedKeys).containsExactly(MIXED_CASE_KEY)
        assertThat(result!!.images.keys).containsExactly(MIXED_CASE_KEY)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors).isEmpty()
    }

    @Test
    fun `should attach the assigned photo when the product images cell holds only a placeholder`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(SKU_KEY), movedKeys)
        val row = fixture.imageRow(productImages = listOf(PLACEHOLDER), rowNumber = FIRST_ROW_NUMBER, sku = SKU)

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(row),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU")),
        )

        assertThat(movedKeys).containsExactly(SKU_KEY)
        assertThat(result!!.images.keys).containsExactly(SKU_KEY)
    }

    @Test
    fun `should attach the assigned photo and ignore a placeholder option image of a new product`() {
        assertPlaceholderOptionImageIsIgnored(coreImprovementsEnabled = true)
    }

    @Test
    fun `should attach the assigned photo and ignore a placeholder option image without core improvements`() {
        assertPlaceholderOptionImageIsIgnored(coreImprovementsEnabled = false)
    }

    @Test
    fun `should keep failing a placeholder option image when the job has no assigned list`() {
        assertPlaceholderOptionImageStillFails(assignedImages = null, llmBulkUploadAndActionsEnabled = true)
    }

    @Test
    fun `should keep failing a placeholder option image when the experiment is off at job time`() {
        assertPlaceholderOptionImageStillFails(
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU")),
            llmBulkUploadAndActionsEnabled = false,
        )
    }

    @Test
    fun `should skip a key missing from storage at move time and keep the product`() {
        assertMissingKeyIsSkippedAndProductKept(coreImprovementsEnabled = false)
    }

    @Test
    fun `should skip a key missing from storage at move time and keep the product with core improvements`() {
        assertMissingKeyIsSkippedAndProductKept(coreImprovementsEnabled = true)
    }

    @Test
    fun `should save a new product as draft when its only assigned key is missing at move time`() {
        assertOnlyMissingKeySavesDraft(coreImprovementsEnabled = false)
    }

    @Test
    fun `should save a new product as draft when its only assigned key is missing with core improvements`() {
        assertOnlyMissingKeySavesDraft(coreImprovementsEnabled = true)
    }

    @Test
    fun `should keep an update's current images when its assigned key is missing at move time`() {
        assertUpdateKeepsCurrentImagesWhenKeyMissing(coreImprovementsEnabled = false)
    }

    @Test
    fun `should keep an update's current images when its assigned key is missing with core improvements`() {
        assertUpdateKeepsCurrentImagesWhenKeyMissing(coreImprovementsEnabled = true)
    }

    @Test
    fun `should throw instead of skipping when moving an assigned key fails`() {
        val brandToken = fixture.seedBrandWithOwner()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = setOf(SKU_KEY, SECOND_SKU_KEY),
            keysFailingOnMove = setOf(SKU_KEY),
        )
        val importLogger = RecordingImportLogger()

        val exception = assertThrows<IllegalStateException> {
            fixture.reconcileNewProduct(
                matcher = matcher,
                brandToken = brandToken,
                importRunToken = importRunToken,
                rows = listOf(newProductRow()),
                importLogger = importLogger,
                assignedImages = listOf(assignedImage(SKU_KEY, "SKU"), assignedImage(SECOND_SKU_KEY, "SKU")),
            )
        }

        assertThat(exception).hasMessage("Moving $SKU_KEY to the image bucket failed")
        assertThat(importLogger.rowWarningErrors).isEmpty()
    }

    @Test
    fun `should skip an assigned photo whose slot this job does not know`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(SKU_KEY, SECOND_SKU_KEY), movedKeys)

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(
                assignedImage(SKU_KEY, "SKU").copy(slot = "A_LATER_SLOT"),
                assignedImage(SECOND_SKU_KEY, "SKU"),
            ),
        )

        assertThat(movedKeys).containsExactly(SECOND_SKU_KEY)
        assertThat(result!!.images.keys).containsExactly(SECOND_SKU_KEY)
    }

    @Test
    fun `should set an assigned photo as the image of its options and keep it once in the product's photos`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(SKU_KEY, SECOND_SKU_KEY), movedKeys)
        val redRow = optionRow(FIRST_ROW_NUMBER, "Red")
        val blueRow = optionRow(FIRST_ROW_NUMBER + 1, "Blue")
        val greenRow = optionRow(FIRST_ROW_NUMBER + 2, "Green")

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(redRow, blueRow, greenRow),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(
                assignedImage(SKU_KEY, "SKU"),
                assignedOptionImage(SKU_KEY, FIRST_ROW_NUMBER),
                assignedOptionImage(SKU_KEY, FIRST_ROW_NUMBER + 1),
                assignedImage(SECOND_SKU_KEY, "SKU"),
            ),
        )

        assertThat(movedKeys).containsExactly(SKU_KEY, SECOND_SKU_KEY)
        assertThat(result!!.images.keys).containsExactly(SKU_KEY, SECOND_SKU_KEY)
        assertThat(redRow.productOrOptionData.productImages).containsExactly(SKU_KEY, SECOND_SKU_KEY)
        assertThat(redRow.productOrOptionData.optionImage).isEqualTo(SKU_KEY)
        assertThat(blueRow.productOrOptionData.optionImage).isEqualTo(SKU_KEY)
        assertThat(greenRow.productOrOptionData.optionImage).isNull()
        fixture.assertMatchCount(Path.SKU, coreImprovements = false, dryRun = false, count = 2)
    }

    @Test
    fun `should set an assigned photo only on options whose option image is empty`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(SKU_KEY, HERO_FILE_NAME), movedKeys)
        val firstRow = optionRow(FIRST_ROW_NUMBER, "Green")
        val redRow = optionRow(FIRST_ROW_NUMBER + 1, "Red")
        val blueRow = optionRow(FIRST_ROW_NUMBER + 2, "Blue", optionImage = HERO_FILE_NAME)

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(firstRow, redRow, blueRow),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(
                assignedImage(SKU_KEY, "SKU"),
                assignedOptionImage(SKU_KEY, FIRST_ROW_NUMBER + 1),
                assignedOptionImage(SKU_KEY, FIRST_ROW_NUMBER + 2),
            ),
        )

        assertThat(movedKeys).containsExactly(SKU_KEY, HERO_FILE_NAME)
        assertThat(result!!.images.keys).containsExactly(SKU_KEY, HERO_FILE_NAME)
        assertThat(firstRow.productOrOptionData.productImages).containsExactly(SKU_KEY)
        assertThat(firstRow.productOrOptionData.optionImage).isNull()
        assertThat(redRow.productOrOptionData.optionImage).isEqualTo(SKU_KEY)
        assertThat(blueRow.productOrOptionData.optionImage).isEqualTo(HERO_FILE_NAME)
    }

    @Test
    fun `should record a matcher name it does not know under the unknown matcher path`() {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(brandToken, setOf(SKU_KEY), movedKeys)

        fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(assignedImage(SKU_KEY, "A_LATER_MATCHER")),
        )

        assertThat(movedKeys).containsExactly(SKU_KEY)
        fixture.assertMatchCount(Path.UNKNOWN_MATCHER, coreImprovements = false, dryRun = false, count = 1)
    }

    @Test
    fun `should save a new product as draft when an attached photo comes from a stay-draft matcher`() {
        val result = reconcileNewProductWithAssignedImages(listOf(assignedImage(SKU_KEY, "SKU", stayDraft = true)))

        assertThat(result!!.images.keys).containsExactly(SKU_KEY)
        assertThat(result.processingWarnings).containsExactly(IMAGE_MATCHED_SAVE_AS_DRAFT)
    }

    @Test
    fun `should save a new product as draft when one of its mixed attached photos comes from a stay-draft matcher`() {
        val result = reconcileNewProductWithAssignedImages(
            listOf(assignedImage(SKU_KEY, "SKU"), assignedImage(SECOND_SKU_KEY, "STYLE_CODE", stayDraft = true)),
        )

        assertThat(result!!.images.keys).containsExactly(SKU_KEY, SECOND_SKU_KEY)
        assertThat(result.processingWarnings).containsExactly(IMAGE_MATCHED_SAVE_AS_DRAFT)
    }

    @Test
    fun `should not save as draft when the attached photos come from keep-template matchers`() {
        val result = reconcileNewProductWithAssignedImages(listOf(assignedImage(SKU_KEY, "SKU")))

        assertThat(result!!.processingWarnings).isEmpty()
    }

    @Test
    fun `should count a stay-draft photo on a dry run`() {
        val result = reconcileNewProductWithAssignedImages(
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU", stayDraft = true)),
            persistImages = false,
        )

        assertThat(result!!.processingWarnings).containsExactly(IMAGE_MATCHED_SAVE_AS_DRAFT)
    }

    @Test
    fun `should not count a stay-draft photo skipped at move time`() {
        val result = reconcileNewProductWithAssignedImages(
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU", stayDraft = true), assignedImage(SECOND_SKU_KEY, "SKU")),
            keysMissingFromStorage = setOf(SKU_KEY),
        )

        assertThat(result!!.images.keys).containsExactly(SECOND_SKU_KEY)
        assertThat(result.processingWarnings).containsExactly(IMAGE_SKIPPED_SAVE_AS_DRAFT)
    }

    @Test
    fun `should give only the missing-image warning when the only stay-draft photo is skipped at move time`() {
        val result = reconcileNewProductWithAssignedImages(
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU", stayDraft = true)),
            keysMissingFromStorage = setOf(SKU_KEY),
        )

        assertThat(result!!.processingWarnings).containsExactly(IMAGE_MISSING_SAVE_AS_DRAFT)
    }

    @Test
    fun `should give both draft warnings when a stay-draft photo moves and another assigned photo is skipped`() {
        val result = reconcileNewProductWithAssignedImages(
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU", stayDraft = true), assignedImage(SECOND_SKU_KEY, "SKU")),
            keysMissingFromStorage = setOf(SECOND_SKU_KEY),
        )

        assertThat(result!!.images.keys).containsExactly(SKU_KEY)
        assertThat(result.processingWarnings)
            .containsExactlyInAnyOrder(IMAGE_MATCHED_SAVE_AS_DRAFT, IMAGE_SKIPPED_SAVE_AS_DRAFT)
    }

    @Test
    fun `should not save an update as draft when its attached photo comes from a stay-draft matcher`() {
        val brandToken = fixture.seedBrandWithOwner()
        val matcher = buildMatcher(brandToken, setOf(PRODUCT_NAME_FILE_KEY))

        val result = reconcileUpdate(
            matcher = matcher,
            brandToken = brandToken,
            row = updateRow(),
            importLogger = RecordingImportLogger(),
            assignedImages = listOf(
                assignedImage(PRODUCT_NAME_FILE_KEY, AssignedImage.PRODUCT_NAME_MATCHER_NAME, stayDraft = true),
            ),
        )

        assertThat(result!!.images.keys).containsExactly(PRODUCT_NAME_FILE_KEY)
        assertThat(result.processingWarnings).isEmpty()
    }

    @Test
    fun `should not raise the stay-draft warning when the job has no assigned list`() {
        val result = reconcileNewProductWithAssignedImages(assignedImages = null)

        assertThat(result!!.images.keys).containsExactly(PRODUCT_NAME_FILE_KEY)
        assertThat(result.processingWarnings).isEmpty()
    }

    @Test
    fun `should not raise the stay-draft warning when the experiment is off at job time`() {
        val result = reconcileNewProductWithAssignedImages(
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU", stayDraft = true)),
            llmBulkUploadAndActionsEnabled = false,
        )

        assertThat(result!!.images.keys).containsExactly(PRODUCT_NAME_FILE_KEY)
        assertThat(result.processingWarnings).isEmpty()
    }

    private fun assertPlaceholderOptionImageIsIgnored(coreImprovementsEnabled: Boolean) {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(SKU_KEY),
            movedKeys = movedKeys,
            coreImprovementsEnabled = coreImprovementsEnabled,
        )
        val importLogger = RecordingImportLogger()
        val optionRow = placeholderOptionRow()

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow(), optionRow),
            importLogger = importLogger,
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU")),
        )

        assertThat(movedKeys).containsExactly(SKU_KEY)
        assertThat(result!!.images.keys).containsExactly(SKU_KEY)
        assertThat(result.processingWarnings).isEmpty()
        assertThat(optionRow.productOrOptionData.optionImage).isNull()
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors).isEmpty()
    }

    private fun assertPlaceholderOptionImageStillFails(
        assignedImages: List<AssignedImage>?,
        llmBulkUploadAndActionsEnabled: Boolean,
    ) {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(SKU_KEY),
            movedKeys = movedKeys,
            llmBulkUploadAndActionsEnabled = llmBulkUploadAndActionsEnabled,
        )
        val importLogger = RecordingImportLogger()
        val optionRow = placeholderOptionRow()

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow(), optionRow),
            importLogger = importLogger,
            assignedImages = assignedImages,
        )

        assertThat(result).isNull()
        assertThat(movedKeys).isEmpty()
        assertThat(optionRow.productOrOptionData.optionImage).isEqualTo(PLACEHOLDER)
        assertThat(importLogger.rowErrors.map { it.second.key }).containsExactly(MISSING_IMAGE_FILES_ERROR_KEY)
    }

    private fun assertMissingKeyIsSkippedAndProductKept(coreImprovementsEnabled: Boolean) {
        val brandToken = fixture.seedBrandWithOwner()
        val movedKeys = mutableListOf<String>()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(SKU_KEY, SECOND_SKU_KEY),
            movedKeys = movedKeys,
            keysMissingFromStorage = setOf(SKU_KEY),
            coreImprovementsEnabled = coreImprovementsEnabled,
        )
        val importLogger = RecordingImportLogger()
        val row = newProductRow()

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(row),
            importLogger = importLogger,
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU"), assignedImage(SECOND_SKU_KEY, "SKU")),
        )

        assertThat(movedKeys).containsExactly(SECOND_SKU_KEY)
        assertThat(result!!.images.keys).containsExactly(SECOND_SKU_KEY)
        assertThat(result.processingWarnings).containsExactly(IMAGE_SKIPPED_SAVE_AS_DRAFT)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors.map { (warningRow, warning) -> warningRow to warning.key })
            .containsExactly(row to CONVERSION_IMAGE_SKIPPED)
    }

    private fun assertOnlyMissingKeySavesDraft(coreImprovementsEnabled: Boolean) {
        val brandToken = fixture.seedBrandWithOwner()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(SKU_KEY),
            keysMissingFromStorage = setOf(SKU_KEY),
            coreImprovementsEnabled = coreImprovementsEnabled,
        )
        val importLogger = RecordingImportLogger()

        val result = fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = importLogger,
            assignedImages = listOf(assignedImage(SKU_KEY, "SKU")),
        )

        assertThat(result!!.images).isEmpty()
        assertThat(result.processingWarnings).containsExactly(IMAGE_MISSING_SAVE_AS_DRAFT)
        assertThat(importLogger.rowErrors).isEmpty()
        assertThat(importLogger.rowWarningErrors.map { it.second.key }).containsExactly(CONVERSION_IMAGE_SKIPPED)
    }

    private fun assertUpdateKeepsCurrentImagesWhenKeyMissing(coreImprovementsEnabled: Boolean) {
        val brandToken = fixture.seedBrandWithOwner()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(PRODUCT_NAME_FILE_KEY),
            keysMissingFromStorage = setOf(PRODUCT_NAME_FILE_KEY),
            coreImprovementsEnabled = coreImprovementsEnabled,
        )
        val importLogger = RecordingImportLogger()
        val row = updateRow()

        val result = reconcileUpdate(
            matcher = matcher,
            brandToken = brandToken,
            row = row,
            importLogger = importLogger,
            assignedImages = listOf(assignedImage(PRODUCT_NAME_FILE_KEY, AssignedImage.PRODUCT_NAME_MATCHER_NAME)),
        )

        assertThat(row.productOrOptionData.productImages).containsExactly(CURRENT_IMAGE_URL)
        assertThat(result!!.images.keys).containsExactly(CURRENT_IMAGE_URL)
        assertThat(importLogger.rowWarningErrors.map { it.second.key }).containsExactly(EDIT_IMAGE_SKIPPED)
    }

    private fun reconcileNewProductWithAssignedImages(
        assignedImages: List<AssignedImage>?,
        keysMissingFromStorage: Set<String> = setOf(),
        llmBulkUploadAndActionsEnabled: Boolean = true,
        persistImages: Boolean = true,
    ): ReconciledImages? {
        val brandToken = fixture.seedBrandWithOwner()
        val matcher = buildMatcher(
            brandToken = brandToken,
            uploadedImageKeys = setOf(PRODUCT_NAME_FILE_KEY, SKU_KEY, SECOND_SKU_KEY),
            keysMissingFromStorage = keysMissingFromStorage,
            llmBulkUploadAndActionsEnabled = llmBulkUploadAndActionsEnabled,
        )
        return fixture.reconcileNewProduct(
            matcher = matcher,
            brandToken = brandToken,
            importRunToken = importRunToken,
            rows = listOf(newProductRow()),
            importLogger = RecordingImportLogger(),
            assignedImages = assignedImages,
            persistImages = persistImages,
        )
    }

    private fun buildMatcher(
        brandToken: Token<BRAND>,
        uploadedImageKeys: Set<String>,
        movedKeys: MutableList<String> = mutableListOf(),
        keysMissingFromStorage: Set<String> = setOf(),
        llmBulkUploadAndActionsEnabled: Boolean = true,
        coreImprovementsEnabled: Boolean = false,
    ): BulkImportImageMatcher {
        return fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = uploadedImageKeys,
            movedKeys = movedKeys,
            keysMissingFromStorage = keysMissingFromStorage,
            llmBulkUploadAndActionsEnabled = llmBulkUploadAndActionsEnabled,
            coreImprovementsEnabled = coreImprovementsEnabled,
            matchImagesByProductName = true,
        )
    }

    private fun reconcileUpdate(
        matcher: BulkImportImageMatcher,
        brandToken: Token<BRAND>,
        row: ProductOrOptionDataRow,
        importLogger: RecordingImportLogger,
        assignedImages: List<AssignedImage>,
    ): ReconciledImages? {
        return matcher.reconcileImagesAndLogAnyErrors(
            brandToken = brandToken,
            productOrOptionDataRows = listOf(row),
            importRunToken = importRunToken,
            productOrOptionDataList = listOf(row.productOrOptionData),
            isDraft = false,
            isEdit = true,
            importLogger = importLogger,
            assignedImages = assignedImages,
        )
    }

    private fun newProductRow(): ProductOrOptionDataRow {
        return fixture.imageRow(productImages = listOf(), rowNumber = FIRST_ROW_NUMBER, sku = SKU)
    }

    private fun placeholderOptionRow(): ProductOrOptionDataRow {
        return fixture.imageRow(
            productImages = listOf(),
            optionImage = PLACEHOLDER,
            rowNumber = FIRST_ROW_NUMBER + 1,
            sku = "BC-02",
            option1Name = "Color",
            option1Value = "Blue",
        )
    }

    private fun updateRow(): ProductOrOptionDataRow {
        val existingProduct = Product(
            token = Token.generate<PRODUCT>().id,
            images = listOf(Image(url = CURRENT_IMAGE_URL, sequence = 0L)),
        )
        return fixture.imageRow(
            productImages = listOf(),
            existingProduct = existingProduct,
            rowNumber = FIRST_ROW_NUMBER,
            sku = SKU,
        )
    }

    private fun optionRow(rowNumber: Int, color: String, optionImage: String? = null): ProductOrOptionDataRow {
        return fixture.imageRow(
            productImages = listOf(),
            optionImage = optionImage,
            rowNumber = rowNumber,
            sku = "$SKU-$color",
            option1Name = "Color",
            option1Value = color,
        )
    }

    private fun assignedOptionImage(key: String, rowNumber: Int): AssignedImage {
        return assignedImage(key, "SKU").copy(rowNumber = rowNumber, slot = AssignedImage.OPTION_SLOT)
    }

    private fun assignedImage(key: String, matcherName: String, stayDraft: Boolean = false): AssignedImage {
        return AssignedImage(
            key = key,
            rowNumber = FIRST_ROW_NUMBER,
            slot = AssignedImage.PRODUCT_SLOT,
            matcherName = matcherName,
            stayDraft = stayDraft,
        )
    }
}
