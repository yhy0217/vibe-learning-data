package com.faire.catalogs.bulk_products

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.bulk_products.service.BulkExportInformationSheetData
import com.faire.catalogs.bulk_products.service.BulkUploaderLocalizedStrings
import com.faire.catalogs.bulk_products.service.ProductOrOptionStatusTranslationProvider
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.localization.FakeEnglishStringTranslator
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LEGACY_IMAGE_INSTRUCTIONS = "IMAGE INSTRUCTIONS\n" +
    "- Enter the file names or URLs of the images you are uploading in the \"Image\" columns, separated by a space. " +
    "When listing file names, the extension (i.e. \".jpg\") is optional.\n" +
    "- Upload your image files to your Faire portal in the Bulk Upload tab.\n" +
    "- You can only add a product with a Product Status of \"Active\" if it has at least one image. " +
    "Any \"Active\" products with 0 images will be rejected. You can upload \"Draft\" products without images."

private const val LEGACY_IMAGE_TIPS = "IMAGE TIPS\n" +
    "- Images will be added to the product in the order they are imported from the spreadsheet.\n" +
    "- Make sure the leftmost image in the first row for the product is the one you want to be the hero image. " +
    "That image will be the one shown on product tiles for your product.\n" +
    "- You can import up to 10 images per product. You can add 1 image per option."

private const val IMAGE_INSTRUCTIONS = "IMAGE INSTRUCTIONS\n" +
    "- List every product’s images in the Product Images column. Enter each photo’s file name or an image link, " +
    "with a space or a comma between them. You can leave out the file extension (.jpg).\n" +
    "- Upload your photos together with this file. We accept JPG, PNG, and WebP files up to 50 MB each.\n" +
    "- Image links need to be public and open the image itself, not a folder or a web page. " +
    "Google Drive and Dropbox links work when anyone with the link can view the image.\n" +
    "- Published products need at least 1 image. If a new product has no image, or we can’t add an image you " +
    "listed, we’ll save it as a Draft and tell you what to fix.\n" +
    "- You can upload Draft products without images."

private const val IMAGE_TIPS = "IMAGE TIPS\n" +
    "- We add images in the order you list them. The first image in a product’s first row is your hero image, " +
    "the one shown on your product tiles.\n" +
    "- You can add up to 10 images per product and 1 image per option.\n" +
    "- Name your photos with the product’s SKU, like TS-1042-BLK.jpg, TS-1042-BLK-2.jpg, or TS-1042-BLK_front.jpg, " +
    "and we will automatically match photos to correct products.\n" +
    "- Still list your images whenever you can. We can’t match every file name, and we won’t add a photo that fits " +
    "more than 1 product."

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkExportInformationSheetDataTest {
    private val brandToken: Token<BRAND> = Token.generate()
    private val stringTranslator = FakeEnglishStringTranslator()
    private val brandCatalogLocaleKeyProvider: BrandCatalogLocaleKeyProvider = mockk {
        every { getDefaultLocaleKeyForCurrentSession() } returns LocaleKey.ENGLISH
    }
    private val bulkUploaderLocalizedStrings = BulkUploaderLocalizedStrings(
        stringTranslator = stringTranslator,
        sheetNames = mockk(relaxed = true),
        productVariationOptionNamesProvider = mockk(relaxed = true),
        moneyFormatter = mockk(relaxed = true),
        currentUserEntityProvider = mockk(relaxed = true),
        productOptionPriceConstraints = mockk(relaxed = true),
        productVariationHelper = mockk(relaxed = true),
        brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
        settings = mockk(relaxed = true),
    )

    @Test
    fun `instructions sheet keeps the current image instructions and tips when LLM bulk upload is off`() {
        val texts = instructionsSheetTexts(llmBulkUploadAndActionsEnabled = false, coreImprovementsEnabled = true)

        assertThat(texts).contains(LEGACY_IMAGE_INSTRUCTIONS, LEGACY_IMAGE_TIPS)
        assertThat(texts).doesNotContain(IMAGE_INSTRUCTIONS, IMAGE_TIPS)
    }

    @Test
    fun `instructions sheet keeps the current image instructions and tips when core improvements are off`() {
        val texts = instructionsSheetTexts(llmBulkUploadAndActionsEnabled = true, coreImprovementsEnabled = false)

        assertThat(texts).contains(LEGACY_IMAGE_INSTRUCTIONS, LEGACY_IMAGE_TIPS)
        assertThat(texts).doesNotContain(IMAGE_INSTRUCTIONS, IMAGE_TIPS)
    }

    @Test
    fun `instructions sheet shows the new image instructions and tips when LLM bulk upload and core improvements are on`() {
        val texts = instructionsSheetTexts(llmBulkUploadAndActionsEnabled = true, coreImprovementsEnabled = true)

        assertThat(texts).contains(IMAGE_INSTRUCTIONS, IMAGE_TIPS)
        assertThat(texts).doesNotContain(LEGACY_IMAGE_INSTRUCTIONS, LEGACY_IMAGE_TIPS)
    }

    private fun instructionsSheetTexts(llmBulkUploadAndActionsEnabled: Boolean, coreImprovementsEnabled: Boolean): List<String> {
        val settings: Settings = mockk {
            every { get(brandToken, ENABLE_LLM_BULK_UPLOAD_AND_ACTIONS_261113) } returns llmBulkUploadAndActionsEnabled
            every { get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008) } returns coreImprovementsEnabled
        }
        val sheet = buildInformationSheetData(settings).getInstructionsSheet(brandToken)
        return sheet.rows.flatMap { it.cells }.mapNotNull { it.value as? String }
    }

    private fun buildInformationSheetData(settings: Settings): BulkExportInformationSheetData {
        return BulkExportInformationSheetData(
            stringTranslator = stringTranslator,
            productOrOptionStatusTranslationProvider = ProductOrOptionStatusTranslationProvider(stringTranslator),
            bulkUploaderLocalizedStrings = bulkUploaderLocalizedStrings,
            brandTokenProvider = mockk { every { getIfInScope() } returns null },
            localeKeyProvider = mockk(relaxed = true),
            brandCatalogLocaleKeyProvider = brandCatalogLocaleKeyProvider,
            urlFactoryBuilderProvider = mockk(relaxed = true),
            settings = settings,
        )
    }
}
