package com.faire.layout.homepage

import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataWithImageFanTiles
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator
import com.faire.layout_compiler.layout_enrichment.ShortcutImageFanTilePopulator
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.VisualNavigationCategoryTile
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CUSTOM_TOKEN = "customCategory:"
private const val LOCAL_TOKEN = "localCategory:"
private const val CUSTOM_NAME = "Custom"
private const val LOCAL_NAME = "Local"
private const val CUSTOM_SUBTITLE = "Custom products"
private const val LOCAL_SUBTITLE = "Brands based near you"
private const val CUSTOM_URL = "/category/custom"
private const val LOCAL_URL = "/category/local"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ShortcutImageFanTilePopulatorTest {
    private val categoryPopulator = mockk<ImageFanTileLayoutElementDataPopulator>()
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil>()
    private val stringTranslator = mockk<StringTranslator>()
    private val populator = ShortcutImageFanTilePopulator(
        categoryPopulator = categoryPopulator,
        categoryCtaLinkUtil = categoryCtaLinkUtil,
        layoutEntitiesProvider = mockk(),
        urlFactoryBuilderProvider = mockk(),
        sduiNavigationLinkResolver = mockk(),
        stringTranslator = stringTranslator,
        settings = mockk(),
    )

    @Test
    fun `custom shortcut limits default images on mobile`() {
        val category = Category(pathIdentifier = CUSTOM_PRODUCTS, name = CUSTOM_NAME)
        val data = imageFanData(CUSTOM_TOKEN)
        val context = contextWithCategories(category)
        every { categoryCtaLinkUtil.getCtaLinkUrl(listOf(category)) } returns "https://www.faire.com$CUSTOM_URL".toHttpUrl()
        every { stringTranslator.get("layout.homepage.shortcut.custom.subtitle") } returns CUSTOM_SUBTITLE
        every { categoryPopulator.getMaxImages() } returns 1

        val mobileTile = populator.toLayoutElementImageFanTileMap(context, data).getValue(CUSTOM_TOKEN)

        every { categoryPopulator.getMaxImages() } returns 2
        val webTile = populator.toLayoutElementImageFanTileMap(context, data).getValue(CUSTOM_TOKEN)

        with(webTile) {
            assertThat(ctaLink).isEqualTo(CUSTOM_URL)
            assertThat(visualNavigationCategoryTile).isEqualTo(
                VisualNavigationCategoryTile(name = CUSTOM_NAME, categoryPathIdentifier = CUSTOM_PRODUCTS, subtitle = CUSTOM_SUBTITLE),
            )
            assertThat(images).hasSize(2)
        }
        assertThat(mobileTile).isEqualTo(webTile.copy(images = webTile.images.take(1)))
    }

    @Test
    fun `local shortcut uses effective keys and does not invent fallback images`() {
        val category = Category(pathIdentifier = LOCAL_PRODUCTS, name = LOCAL_NAME)
        val context = contextWithCategories(category)
        val data = imageFanData(CUSTOM_TOKEN)
        context.setModifiedRecoveryKeys(data, listOf(LOCAL_TOKEN))
        every { categoryCtaLinkUtil.getCtaLinkUrl(listOf(category)) } returns "https://www.faire.com$LOCAL_URL".toHttpUrl()
        every { stringTranslator.get("categories.local") } returns LOCAL_NAME
        every { stringTranslator.get("layout.homepage_shortcuts.based_in_country_brands.generic") } returns LOCAL_SUBTITLE
        every { categoryPopulator.getMaxImages() } returns 2

        val tiles = populator.toLayoutElementImageFanTileMap(context, data)

        assertThat(tiles.keys).containsExactly(LOCAL_TOKEN)
        with(tiles.getValue(LOCAL_TOKEN)) {
            assertThat(ctaLink).isEqualTo(LOCAL_URL)
            assertThat(images).isEmpty()
            assertThat(visualNavigationCategoryTile).isEqualTo(
                VisualNavigationCategoryTile(name = LOCAL_NAME, categoryPathIdentifier = LOCAL_PRODUCTS, subtitle = LOCAL_SUBTITLE),
            )
        }
    }

    private fun imageFanData(vararg tokens: String): LayoutElementRecommenderDataWithImageFanTiles {
        return LayoutElementRecommenderDataWithImageFanTiles(
            layoutElement = LayoutElement(tokens = tokens.toList()),
            layoutElementIdentifier = null,
            layoutElementRecommenderClassName = null,
            categoryPageIdentifier = null,
        )
    }

    private fun contextWithCategories(vararg categories: Category): UnimplementedLayoutCompilerContext {
        return object : UnimplementedLayoutCompilerContext() {
            override val navigationTree = CategoryTree(
                localeKey = LocaleKey.ENGLISH,
                generalCategories = categories.toList(),
                personalizedCategoriesProvider = { listOf() },
                name = "test",
            )
            override val retailer: LayoutRetailer? = null
        }
    }
}
