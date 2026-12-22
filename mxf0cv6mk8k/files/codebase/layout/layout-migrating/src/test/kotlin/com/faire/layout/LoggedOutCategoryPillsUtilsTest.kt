package com.faire.layout

import com.faire.category.CategoryTree
import com.faire.category.SubcategoryProductImageCache
import com.faire.category.navigation.NavigationTreeMigrationUtils
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.seo.TopCategoriesService
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LoggedOutCategoryPillsUtilsTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val navigationTreeMigrationUtils = mockk<NavigationTreeMigrationUtils>()
    private val stringTranslator = mockk<StringTranslator>()
    private val topCategoriesService = mockk<TopCategoriesService>()
    private val subcategoryProductImageCache = mockk<SubcategoryProductImageCache>()

    private val loggedOutCategoryPillsUtils = LoggedOutCategoryPillsUtils(
        subcategoryProductImageCache = subcategoryProductImageCache,
        navigationTreeMigrationUtils = navigationTreeMigrationUtils,
        stringTranslator = stringTranslator,
        topCategoriesService = topCategoriesService,
    )

    @Test
    fun `buildCarouselData creates suppliers page category tiles with images and links`() {
        val bath = category(
            name = "Bath",
            pathIdentifier = "home_living|bath",
            urlId = "Bath",
            imageUrl = "https://cdn.faire.com/images/home_living%7Cbath-lo.jpg",
        )
        val bedding = category(
            name = "Bedding",
            pathIdentifier = "home_living|bedding",
            urlId = "Bedding",
            imageUrl = "https://cdn.faire.com/images/home_living%7Cbedding-lo.jpg",
        )
        val homeLiving = category(name = "Home & Living", pathIdentifier = "home_living", urlId = "Home & Living")
        every { subcategoryProductImageCache.getImagesByPathIdentifier(listOf()) } returns mapOf()

        val tiles = loggedOutCategoryPillsUtils.buildCarouselData(
            categories = listOf(bath, bedding),
            pathIdentifierToAncestors = mapOf(
                "home_living|bath" to listOf(homeLiving),
                "home_living|bedding" to listOf(homeLiving),
            ),
            isSuppliersPage = true,
        ).map { it.categoryTile!! }

        assertThat(tiles.map { it.name }).containsExactly("Bath", "Bedding")
        assertThat(tiles.map { it.image!!.url }).containsExactly(
            "https://cdn.faire.com/images/home_living%7Cbath-lo.jpg",
            "https://cdn.faire.com/images/home_living%7Cbedding-lo.jpg",
        )
        assertThat(tiles.map { it.ctaLink }).containsExactly(
            "/suppliers/Home & Living/subcategory/Bath",
            "/suppliers/Home & Living/subcategory/Bedding",
        )
        assertThat(tiles.map { it.categoryPathIdentifier }).containsExactly(
            "home_living|bath",
            "home_living|bedding",
        )
    }

    @Test
    fun `buildCarouselData resolves pills without a tagged image in a single batch`() {
        val bath = category(name = "Bath", pathIdentifier = "home_living|bath", urlId = "Bath")
        val bedding = category(name = "Bedding", pathIdentifier = "home_living|bedding", urlId = "Bedding")
        every { subcategoryProductImageCache.getImagesByPathIdentifier(listOf(bath, bedding)) } returns mapOf(
            "home_living|bath" to Image(url = "https://cdn.faire.com/images/resolved-bath.jpg"),
            "home_living|bedding" to Image(url = "https://cdn.faire.com/images/resolved-bedding.jpg"),
        )

        val tiles = loggedOutCategoryPillsUtils.buildCarouselData(
            categories = listOf(bath, bedding),
            pathIdentifierToAncestors = mapOf(),
        ).map { it.categoryTile!! }

        assertThat(tiles.map { it.image?.url }).containsExactly(
            "https://cdn.faire.com/images/resolved-bath.jpg",
            "https://cdn.faire.com/images/resolved-bedding.jpg",
        )
    }

    @Test
    fun `buildCarouselData only looks up pills that have no tagged image`() {
        val bath = category(
            name = "Bath",
            pathIdentifier = "home_living|bath",
            urlId = "Bath",
            imageUrl = "https://cdn.faire.com/images/tagged-bath.jpg",
        )
        val bedding = category(name = "Bedding", pathIdentifier = "home_living|bedding", urlId = "Bedding")
        every { subcategoryProductImageCache.getImagesByPathIdentifier(listOf(bedding)) } returns mapOf(
            "home_living|bedding" to Image(url = "https://cdn.faire.com/images/resolved-bedding.jpg"),
        )

        val tiles = loggedOutCategoryPillsUtils.buildCarouselData(
            categories = listOf(bath, bedding),
            pathIdentifierToAncestors = mapOf(),
        ).map { it.categoryTile!! }

        assertThat(tiles.map { it.image?.url }).containsExactly(
            "https://cdn.faire.com/images/tagged-bath.jpg",
            "https://cdn.faire.com/images/resolved-bedding.jpg",
        )
    }

    @Test
    fun `buildCarouselData leaves a pill without an image when none can be resolved`() {
        val bath = category(name = "Bath", pathIdentifier = "home_living|bath", urlId = "Bath")
        every { subcategoryProductImageCache.getImagesByPathIdentifier(listOf(bath)) } returns mapOf()

        val tiles = loggedOutCategoryPillsUtils.buildCarouselData(
            categories = listOf(bath),
            pathIdentifierToAncestors = mapOf(),
        ).map { it.categoryTile!! }

        assertThat(tiles.single().image).isNull()
    }

    @Test
    fun `getBottomCarouselForAllProducts returns trending categories carousel`() {
        val tree = mockk<CategoryTree>()
        val layoutCompilerContext = mockk<LayoutCompilerContext> {
            every { categoryTree } returns tree
        }
        every { navigationTreeMigrationUtils.getAllBrandsCategoryPathIdentifier() } returns "all_brands"
        every { topCategoriesService.getTopC3Categories(tree) } returns listOf(
            CategoryTile(
                name = "Coffee",
                image = Image(url = "https://cdn.faire.com/images/coffee.jpg"),
                ctaLink = "/suppliers/Food & Drink/subcategory/Beverages/Coffee",
                categoryPathIdentifier = "food_drink|beverages|coffee",
            ),
        )
        every { stringTranslator.get("layout.suppliers_page_trending_categories.title") } returns
            "Brands in trending categories"

        val layoutElement = loggedOutCategoryPillsUtils.getBottomCarouselForAllProducts(layoutCompilerContext)

        assertThat(layoutElement).isNotNull()
        with(layoutElement!!) {
            assertThat(type).isEqualTo(LayoutElement.Type.AVATAR_CAROUSEL)
            assertThat(placement).isEqualTo(LayoutElement.Placement.BOTTOM)
            assertThat(categoryPathIdentifier).isEqualTo("all_brands")
            assertThat(mainText).isEqualTo("Brands in trending categories")
            assertThat(layoutElementData.single().categoryTile!!.name).isEqualTo("Coffee")
        }
    }

    private fun category(
        name: String,
        pathIdentifier: String,
        urlId: String,
        imageUrl: String? = null,
    ): Category {
        return Category(
            name = name,
            pathIdentifier = pathIdentifier,
            urlId = urlId,
            type = Category.Type.PRODUCT,
            images = imageUrl?.let { url ->
                listOf(
                    Image(
                        url = url,
                        tags = listOf(LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG),
                    ),
                )
            } ?: listOf(),
        )
    }
}
