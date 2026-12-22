package com.faire.catalogs.bulk_products

import com.faire.api.isBadRequest
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.CASE_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MINIMUM_ORDER_QUANTITY
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.MIN_ORDER_QUANTITY_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_1_VALUE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.OPTION_IMAGE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_DESCRIPTION
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_IMAGES
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_NAME
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TOKEN
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.PRODUCT_TYPE
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.STATUS_V2
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_RETAIL
import com.faire.catalogs.bulk_products.ProductColumnIdentifier.USD_PRICE_WHOLESALE
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.queries.CatalogsBulkProductImportRunQueries
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.GIFTestUtil
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.persistence.Transactor
import com.faire.proto.data.BulkProductImportRunLog.EntityAction.ENTITY_CREATED
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.DefaultTaxonomyTypeTestUtil
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BLANKET = "Blanket"
private const val FITNESS_SHORTS = "Fitness Short/Pant - Women's"
private const val MATTE_LEGGINGS = "Matte Leggings"
private const val THOR_CAPE = "Thor Cape"
private const val MAX_IMAGE_SIZE_IN_BYTES = 10 * 1024 * 1024

@MiskTest(startService = true)
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkProductsImportImageTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var bulkProductsTestBrandUsers: BulkProductsTestBrandUsers

    @Inject
    private lateinit var bulkImportRunResults: BulkImportRunResults

    @Inject
    private lateinit var testBulkProductSheetCreator: TestBulkProductSheetCreator

    @Inject
    private lateinit var defaultTaxonomyTypeTestUtil: DefaultTaxonomyTypeTestUtil

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var okHttpClientConfiguration: FakeOkHttpClientConfiguration

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBulkProductImageFileStore: BrandBulkProductImageFileStore

    private lateinit var brandUser: BrandUserTester

    private val thorCapeFields = mapOf(
        PRODUCT_NAME to THOR_CAPE,
        STATUS_V2 to "Published",
        PRODUCT_TYPE to BLANKET,
        PRODUCT_DESCRIPTION to "Some Description",
        USD_PRICE_WHOLESALE to 10,
        USD_PRICE_RETAIL to 19.99,
        CASE_QUANTITY to 6,
        MINIMUM_ORDER_QUANTITY to 18,
        MIN_ORDER_QUANTITY_TYPE to "Case Pack",
    )

    @BeforeEach
    fun setUp() {
        listOf(BLANKET, FITNESS_SHORTS).forEach { defaultTaxonomyTypeTestUtil.getOrCreateTaxonomyTypeByEnglishName(it) }
        brandUser = bulkProductsTestBrandUsers.signUpActivatedBrandUser()
    }

    @Test
    @RunJobs
    fun `URL images over the max size are rejected when core improvements and LLM bulk upload are off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        settingsMutator.writeSingleValue(ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113, false)
        val smallImageUrl = "https://example.com/smallImage.jpg"
        val largeImageUrl = "https://example.com/largeImage.jpg"
        serveGif(smallImageUrl, GIFTestUtil.getString(sizeInBytes = MAX_IMAGE_SIZE_IN_BYTES - 1))
        serveGif(largeImageUrl, GIFTestUtil.getString(sizeInBytes = MAX_IMAGE_SIZE_IN_BYTES))

        val result = importLeggingsWithImages(smallImageUrl, largeImageUrl)

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(
                MATTE_LEGGINGS to listOf(
                    "We couldn’t add these images: " +
                        "$largeImageUrl (This image file is too big. Use an image that is 10 MB or smaller.). " +
                        "Upload each image file with your spreadsheet, or check that each image link works and is public. " +
                        "Then upload again.",
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `URL images that are too wide or tall are rejected when core improvements are off`() {
        settingsMutator.writeSingleValue(ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008, false)
        val sizes = listOf(12_000, 12_001)
        val imageUrls = sizes.flatMap { width ->
            sizes.map { height ->
                val imageUrl = "https://example.com/${width}by$height.jpg"
                serveGif(
                    imageUrl,
                    GIFTestUtil.getString(widthInPixels = width.toShort(), heightInPixels = height.toShort()),
                )
                imageUrl
            }
        }
        val tooLarge = "(This image is too large. Resize it so its height and width are 12,000 pixels or less, then upload again.)"

        val result = importLeggingsWithImages(*imageUrls.toTypedArray())

        result.assertOverview(productsWithErrorsCount = 1L)
        assertThat(result.englishMessagesByProductName()).isEqualTo(
            mapOf(
                MATTE_LEGGINGS to listOf(
                    "We couldn’t add these images: " +
                        "${imageUrls[1]} $tooLarge, ${imageUrls[2]} $tooLarge, and ${imageUrls[3]} $tooLarge. " +
                        "Upload each image file with your spreadsheet, or check that each image link works and is public. " +
                        "Then upload again.",
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `filenames with special characters are returned properly from the image upload endpoint`() {
        val runToken = createEmptyImportRun()
        val filename = "ŠpęçîÄł.jpeg"

        val response = testBulkProductSheetCreator.uploadImages(brandUser, runToken, listOf(filename))

        assertThat(response.fileNameUploadSuccess).isEqualTo(mapOf(filename to true))
    }

    @Test
    @RunJobs
    fun `the image batch upload accepts a small number of images and rejects large numbers`() {
        val runToken = createEmptyImportRun()

        val imageNames = listOf("0.jpeg", "1.jpeg")

        val response = testBulkProductSheetCreator.uploadImages(brandUser, runToken, imageNames)

        assertThat(response.fileNameUploadSuccess).isEqualTo(imageNames.associateWith { true })
        assertThat(uploadedImageCount(runToken)).isEqualTo(2L)
        assertThat(brandBulkProductImageFileStore.getImageKeys(brandUser.getBrandToken(), runToken))
            .containsExactlyInAnyOrderElementsOf(imageNames)

        assertThatThrownBy {
            testBulkProductSheetCreator.uploadImages(brandUser, runToken, (0..10).map { "$it.jpeg" })
        }.isBadRequest("Exceeded max images per batch. Please limit to 10 files per request")
        assertThat(uploadedImageCount(runToken)).isEqualTo(2L)
    }

    @Test
    @RunJobs
    fun `options can have option images without product images`() {
        val drStrangeCape = thorCapeFields + mapOf(PRODUCT_NAME to "Dr.Strange Cape", OPTION_IMAGE to "cool.jpg")
        val sizeFields = thorCapeFields + (OPTION_1_NAME to "Size")

        val result = submit(
            rows = listOf(
                sizeFields + mapOf(OPTION_IMAGE to "red.jpg", OPTION_1_VALUE to "S"),
                sizeFields + mapOf(OPTION_IMAGE to "black.jpg", OPTION_1_VALUE to "M"),
                drStrangeCape,
            ),
            imageNames = listOf("red.jpg", "black.jpg", "cool.jpg"),
        )

        result.assertOverview(productsCreatedCount = 2L)
        assertThat(result.englishMessagesByProductName()).isEmpty()
        with(result.product(THOR_CAPE)) {
            assertThat(images).hasSize(2)
            assertThat(images[0]).isNotEqualTo(images[1])
            assertThat(optionWithValue("S").images).hasSize(1)
            assertThat(optionWithValue("M").images).hasSize(1)
        }
        with(result.product("Dr.Strange Cape")) {
            assertThat(images).hasSize(1)
            assertThat(options.single().variations).isEmpty()
            assertThat(options.single().images).hasSize(1)
        }
    }

    @Test
    @RunJobs
    fun `a row with a product image and an option image orders images by row`() {
        val sizeFields = thorCapeFields + (OPTION_1_NAME to "Size")

        val result = submit(
            rows = listOf(
                sizeFields + mapOf(PRODUCT_IMAGES to "pink.png", OPTION_IMAGE to "red.png", OPTION_1_VALUE to "S"),
                sizeFields + mapOf(OPTION_IMAGE to "black.png", OPTION_1_VALUE to "M"),
            ),
            imageNames = listOf("pink.png", "red.png", "black.png"),
        )

        result.assertOverview(productsCreatedCount = 1L)
        assertThat(result.successActions(THOR_CAPE)).containsOnly(ENTITY_CREATED)
        with(result.product(THOR_CAPE)) {
            assertThat(images.map { it.sequence }).containsExactly(0L, 1L, 2L)
            val smallOptionImage = optionWithValue("S").images.single()
            val mediumOptionImage = optionWithValue("M").images.single()
            assertThat(smallOptionImage.sequence).isEqualTo(0L)
            assertThat(mediumOptionImage.sequence).isEqualTo(0L)
            assertThat(images.drop(1).map { it.url }).containsExactly(smallOptionImage.url, mediumOptionImage.url)
        }
    }

    @Test
    @RunJobs
    fun `option images are not populated from the product image when the option image column is blank`() {
        val colorFields = thorCapeFields + mapOf(OPTION_1_NAME to "Color", PRODUCT_IMAGES to "pink.png")

        val result = submit(
            rows = listOf(colorFields + (OPTION_1_VALUE to "Red"), colorFields + (OPTION_1_VALUE to "Blue")),
            imageNames = listOf("pink.png"),
        )

        result.assertOverview(productsCreatedCount = 1L)
        assertThat(result.successActions(THOR_CAPE)).containsOnly(ENTITY_CREATED)
        with(result.product(THOR_CAPE)) {
            assertThat(optionWithValue("Red").images).isEmpty()
            assertThat(optionWithValue("Blue").images).isEmpty()
        }
    }

    @Test
    @RunJobs
    fun `existing product images are removed when they are not in the spreadsheet`() {
        val created = submit(rows = listOf(thorCapeFields + (PRODUCT_IMAGES to "original")), imageNames = listOf("original"))
            .product(THOR_CAPE)
        val originalImageUrl = created.images.single().url!!
        val editRow = thorCapeFields + (PRODUCT_TOKEN to created.token!!)

        val withNewImage = submit(
            rows = listOf(editRow + (PRODUCT_IMAGES to "$originalImageUrl new")),
            imageNames = listOf("new"),
        ).product(THOR_CAPE)
        val newImageUrl = withNewImage.images.last().url!!
        val withoutOriginal = submit(listOf(editRow + mapOf(PRODUCT_IMAGES to newImageUrl, OPTION_IMAGE to "")))
            .product(THOR_CAPE)

        assertThat(withNewImage.images).hasSize(2)
        assertThat(withNewImage.images.first().url).isEqualTo(originalImageUrl)
        assertThat(newImageUrl).isNotEqualTo(originalImageUrl)
        assertThat(withoutOriginal.images.single().url).isEqualTo(newImageUrl)
    }

    private fun importLeggingsWithImages(vararg imageUrls: String): ImportRunResult {
        return submit(
            listOf(
                mapOf(
                    STATUS_V2 to "Published",
                    PRODUCT_NAME to MATTE_LEGGINGS,
                    PRODUCT_TYPE to FITNESS_SHORTS,
                    PRODUCT_DESCRIPTION to "Leggings",
                    CASE_QUANTITY to 6,
                    MINIMUM_ORDER_QUANTITY to 12,
                    MIN_ORDER_QUANTITY_TYPE to "Case Pack",
                    USD_PRICE_WHOLESALE to 55.55,
                    USD_PRICE_RETAIL to 88.88,
                    PRODUCT_IMAGES to imageUrls.joinToString(" "),
                ),
            ),
        )
    }

    private fun serveGif(url: String, content: String) {
        okHttpClientConfiguration.returnResponseForUrl(url, content, 200, "image/gif; charset=iso-8859-1")
    }

    private fun createEmptyImportRun(): Token<BULK_PRODUCT_IMPORT_RUN> {
        return testBulkProductSheetCreator.createImportRunWithProducts(brandUser, listOf())
    }

    private fun uploadedImageCount(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): Long {
        return transactor.callPrimary { session ->
            CatalogsBulkProductImportRunQueries.findByToken(session, runToken).uploadedImageCount
        }
    }

    private fun submit(
        rows: List<Map<ProductColumnIdentifier, Any>>,
        imageNames: List<String> = listOf(),
    ): ImportRunResult = bulkImportRunResults.submit(brandUser, rows, imageNames)

    private fun Product.optionWithValue(value: String): ProductOption {
        return options.single { option -> option.variations.any { it.value_ == value } }
    }
}
