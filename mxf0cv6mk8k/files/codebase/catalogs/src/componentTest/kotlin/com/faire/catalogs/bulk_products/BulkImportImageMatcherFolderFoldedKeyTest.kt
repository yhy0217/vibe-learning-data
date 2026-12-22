package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.metrics.BulkImageMatchMetric.Path
import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

private const val FOLDED_KEY = "shoot_a____img_1.jpg"

private val FRONT = listOf("front.jpg")

private object BulkImportImageMatcherFolderFoldedKeyTestModule : KAbstractModule() {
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
internal class BulkImportImageMatcherFolderFoldedKeyTest {
    @MiskTestModule
    private val module = BulkImportImageMatcherFolderFoldedKeyTestModule

    @Inject
    private lateinit var fixture: BulkImportImageMatcherTestFixture

    @ParameterizedTest
    @ValueSource(strings = ["IMG_1.jpg", "IMG_1", "img_1.JPG"])
    fun `matches a photo uploaded inside a folder by the name typed in the template`(typedName: String) {
        val expectedPath = if (typedName == "IMG_1") Path.NAME_WITHOUT_EXTENSION else Path.EXACT_NAME

        assertThat(movedKeysFor(listOf(FOLDED_KEY), productImages = listOf(typedName))).containsExactly(FOLDED_KEY)
        fixture.assertMatchCount(expectedPath, coreImprovements = false, dryRun = false, count = 1)
    }

    @Test
    fun `matches a camera file name that starts with an underscore inside a folder`() {
        assertThat(movedKeysFor(listOf("shoot_a_____mg_1234.jpg"), productImages = listOf("_MG_1234.JPG")))
            .containsExactly("shoot_a_____mg_1234.jpg")
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "cv5000____front.jpg cv6000____front.jpg | cv5000____front.jpg",
            "shoot_a____front.jpg shoot_b____front.jpg |",
            "a____cv5000____front.jpg b____cv5000____front.jpg |",
        ],
    )
    fun `matches a file in several folders only from the folder named after the row's SKU`(keys: String, movedKey: String?) {
        assertThat(movedKeysFor(keys.split(' '), FRONT, sku = "CV5000")).containsExactlyElementsOf(listOfNotNull(movedKey))
    }

    @Test
    fun `matches the product name to a photo uploaded inside a folder`() {
        assertThat(movedKeysFor(listOf("shoot_a____test_product.jpg"), matchImagesByProductName = true))
            .containsExactly("shoot_a____test_product.jpg")
    }

    @Test
    fun `does not match a photo uploaded inside a folder when the LLM Bulk Upload and Actions experiment is off`() {
        assertThat(movedKeysFor(listOf(FOLDED_KEY), listOf("IMG_1.jpg"), llmBulkUploadAndActionsEnabled = false)).isEmpty()
    }

    private fun movedKeysFor(
        uploadedImageKeys: List<String>,
        productImages: List<String> = listOf(),
        matchImagesByProductName: Boolean = false,
        llmBulkUploadAndActionsEnabled: Boolean = true,
        sku: String? = null,
    ): List<String> {
        val brandToken = fixture.seedBrandWithOwner()
        val importRunToken = Token.generate<BULK_PRODUCT_IMPORT_RUN>()
        val movedKeys = mutableListOf<String>()
        val matcher = fixture.buildMatcher(
            brandToken = brandToken,
            importRunToken = importRunToken,
            uploadedImageKeys = uploadedImageKeys.toCollection(LinkedHashSet()),
            movedKeys = movedKeys,
            matchImagesByProductName = matchImagesByProductName,
            llmBulkUploadAndActionsEnabled = llmBulkUploadAndActionsEnabled,
        )
        val row = fixture.imageRow(productImages = productImages, sku = sku)

        fixture.reconcileNewProduct(matcher, brandToken, importRunToken, listOf(row), RecordingImportLogger())

        return movedKeys
    }
}
