package com.faire.layout_compiler.layout_enrichment

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.APPAREL_PREORDER
import com.faire.category.CategoryPathIdentifiers.NEW_ARRIVALS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.proto.data.Category
import com.faire.proto.data.Category.Type.PRODUCT
import com.faire.proto.data.Image
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BACK_IMAGE_TAG = "back_image"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class VisualNavCategoryTileResolverTest {

    private val navigationTreeService = mockk<NavigationTreeService>(relaxed = true)
    private val navigationTree = mockk<CategoryTree>()
    private val productImageFallbackFetcher = mockk<VisualNavCategoryTileProductImageFallbackFetcher>(relaxed = true)

    private val resolver = VisualNavCategoryTileResolver(navigationTreeService, productImageFallbackFetcher)

    @Test
    fun `getName returns backing category name for All Brands C2`() {
        val backingCategory = Category(pathIdentifier = "apparel", name = "Apparel")
        val allBrandsC2 = Category(pathIdentifier = "$ALL_BRANDS|apparel", name = "Apparel")
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = allBrandsC2.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getName(
            navigateToCategory = allBrandsC2,
            navigateFromCategory = null,
            navigationTree = navigationTree,
        )

        assertThat(result).isEqualTo("Apparel")
    }

    @Test
    fun `getName returns backing category name for All Brands C3`() {
        val backingCategory = Category(pathIdentifier = "apparel|womens_apparel_2", name = "Women's Apparel")
        val allBrandsC3 = Category(pathIdentifier = "$ALL_BRANDS|apparel|womens_apparel_2", name = "Women's Apparel")
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = allBrandsC3.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getName(
            navigateToCategory = allBrandsC3,
            navigateFromCategory = null,
            navigationTree = navigationTree,
        )

        assertThat(result).isEqualTo("Women's Apparel")
    }

    @Test
    fun `getName returns backing category name for Preorder Apparel C3`() {
        val backingCategory = Category(pathIdentifier = "women|activewear", name = "Activewear")
        val preorderApparelC3 = Category(pathIdentifier = "$APPAREL_PREORDER|women|activewear", name = "Activewear")
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = preorderApparelC3.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getName(
            navigateToCategory = preorderApparelC3,
            navigateFromCategory = null,
            navigationTree = navigationTree,
        )

        assertThat(result).isEqualTo("Activewear")
    }

    @Test
    fun `getName returns backing category name for Preorder Apparel C4`() {
        val backingCategory = Category(pathIdentifier = "women|activewear", name = "Activewear")
        val preorderApparelC4 = Category(pathIdentifier = "$APPAREL_PREORDER|spring|women|activewear", name = "Activewear")
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = preorderApparelC4.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getName(
            navigateToCategory = preorderApparelC4,
            navigateFromCategory = null,
            navigationTree = navigationTree,
        )

        assertThat(result).isEqualTo("Activewear")
    }

    @Test
    fun `getImageWithTagForCategory returns the tagged image for a curated node that matches no navigation transition`() {
        // A Featured Brands curated node: type is not PRODUCT and its path matches none of the
        // taxonomy / sale / bestsellers / showroom / new-products transitions, so it falls through
        // to the else branch, which reads the tagged image directly off the node.
        val taggedImage = Image(url = "https://cdn.faire.com/fair-trade-federation-square.jpg", tags = listOf(SQUARE_CATEGORY_IMAGE_TAG))
        val curatedNode = Category(
            pathIdentifier = "featured|fair_trade_federation",
            name = "Fair Trade Federation",
            images = listOf(taggedImage),
        )

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = curatedNode,
            navigateFromCategory = curatedNode,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(taggedImage)
    }

    @Test
    fun `getImageWithTagForCategory returns null for a curated node with no image carrying the tag`() {
        // Same curated node, but its only image is tagged for a different surface — the square tile
        // lookup must not fall back to an unrelated image.
        val curatedNode = Category(
            pathIdentifier = "featured|fair_trade_federation",
            name = "Fair Trade Federation",
            images = listOf(Image(url = "https://cdn.faire.com/fair-trade-federation-hero.jpg", tags = listOf("hero_image"))),
        )

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = curatedNode,
            navigateFromCategory = curatedNode,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getImageWithTagForCategory returns backing category image for All Brands C3`() {
        val backingCategoryImage = Image(
            url = "https://cdn.faire.com/apparel-womens-square.jpg",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
        val backingCategory = Category(
            pathIdentifier = "apparel|womens_apparel_2",
            name = "Women's Apparel",
            images = listOf(backingCategoryImage),
        )
        val allBrandsC2 = Category(pathIdentifier = "$ALL_BRANDS|apparel", name = "Apparel")
        val allBrandsC3 = Category(
            pathIdentifier = "$ALL_BRANDS|apparel|womens_apparel_2",
            name = "Women's Apparel",
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = allBrandsC3.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = allBrandsC3,
            navigateFromCategory = allBrandsC2,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(backingCategoryImage)
    }

    @Test
    fun `getImageWithTagForCategory returns the showroom node's own image instead of its backing category image`() {
        val showroomImage = Image(
            url = "https://cdn.faire.com/showroom-women.jpg",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
        val showroomWomen = Category(pathIdentifier = "$SHOWROOM|women", images = listOf(showroomImage))
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = showroomWomen.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(womenApparelWithImage())

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = showroomWomen,
            navigateFromCategory = Category(pathIdentifier = "women", type = PRODUCT),
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(showroomImage)
    }

    @Test
    fun `getImageWithTagForCategory falls back to the backing category image for a showroom node without one`() {
        val backingCategory = womenApparelWithImage()
        val showroomWomen = Category(pathIdentifier = "$SHOWROOM|women")
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = showroomWomen.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = showroomWomen,
            navigateFromCategory = Category(pathIdentifier = "women", type = PRODUCT),
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(backingCategory.images.single())
    }

    @Test
    fun `getImageWithTagForCategory returns own image for All Brands root node`() {
        val ownImage = Image(
            url = "https://cdn.faire.com/all-brands-square.jpg",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
        val allBrandsRoot = Category(
            pathIdentifier = ALL_BRANDS,
            name = "All Brands",
            images = listOf(ownImage),
        )

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = allBrandsRoot,
            navigateFromCategory = allBrandsRoot,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(ownImage)
    }

    @Test
    fun `getImageWithTagForCategory returns own image for All Brands C2 (not C3)`() {
        val ownImage = Image(
            url = "https://cdn.faire.com/all-brands-apparel-square.jpg",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
        val allBrandsC2 = Category(
            pathIdentifier = "$ALL_BRANDS|apparel",
            name = "Apparel",
            images = listOf(ownImage),
        )

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = allBrandsC2,
            navigateFromCategory = null,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(ownImage)
    }

    @Test
    fun `getImageWithTagForCategory returns backing category image for Preorder Apparel C3`() {
        val backingCategoryImage = Image(
            url = "https://cdn.faire.com/women-activewear-square.jpg",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
        val backingCategory = Category(
            pathIdentifier = "women|activewear",
            name = "Activewear",
            images = listOf(backingCategoryImage),
        )
        val preorderApparelC3 = Category(
            pathIdentifier = "$APPAREL_PREORDER|women|activewear",
            name = "Activewear",
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = preorderApparelC3.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = preorderApparelC3,
            navigateFromCategory = null,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(backingCategoryImage)
    }

    @Test
    fun `getImageWithTagForCategory returns backing category image for Preorder Apparel C4`() {
        val backingCategoryImage = Image(
            url = "https://cdn.faire.com/women-activewear-square.jpg",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
        val backingCategory = Category(
            pathIdentifier = "women|activewear",
            name = "Activewear",
            images = listOf(backingCategoryImage),
        )
        val preorderApparelC4 = Category(
            pathIdentifier = "$APPAREL_PREORDER|spring|women|activewear",
            name = "Activewear",
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = preorderApparelC4.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = preorderApparelC4,
            navigateFromCategory = null,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(backingCategoryImage)
    }

    @Test
    fun `getImageWithTagForCategory returns own image for Preorder Apparel C2 (not C3)`() {
        val ownImage = Image(
            url = "https://cdn.faire.com/preorder-women-square.jpg",
            tags = listOf(SQUARE_CATEGORY_IMAGE_TAG),
        )
        val preorderApparelC2 = Category(
            pathIdentifier = "$APPAREL_PREORDER|women",
            name = "Women",
            images = listOf(ownImage),
        )

        val result = resolver.getImageWithTagForCategory(
            navigateToCategory = preorderApparelC2,
            navigateFromCategory = null,
            navigationTree = navigationTree,
            tag = SQUARE_CATEGORY_IMAGE_TAG,
        )

        assertThat(result).isEqualTo(ownImage)
    }

    @Test
    fun `getFrontAndBackImagesForCategory returns curated images for both tags without touching the fallback fetcher`() {
        // A strict (non-relaxed) fetcher mock: if the resolver called it despite having curated images for
        // both tags, this test would fail with an unanswered-call error instead of silently passing.
        val strictFallbackFetcher = mockk<VisualNavCategoryTileProductImageFallbackFetcher>()
        val resolverUnderTest = VisualNavCategoryTileResolver(navigationTreeService, strictFallbackFetcher)
        val frontImage = Image(url = "https://cdn.faire.com/fair-trade-federation-front.jpg", tags = listOf(SQUARE_CATEGORY_IMAGE_TAG))
        val backImage = Image(url = "https://cdn.faire.com/fair-trade-federation-back.jpg", tags = listOf(BACK_IMAGE_TAG))
        val curatedNode = Category(
            pathIdentifier = "featured|fair_trade_federation",
            name = "Fair Trade Federation",
            images = listOf(frontImage, backImage),
        )

        val (front, back) = resolverUnderTest.getFrontAndBackImagesForCategory(
            navigateToCategory = curatedNode,
            navigateFromCategory = curatedNode,
            navigationTree = navigationTree,
            frontTag = SQUARE_CATEGORY_IMAGE_TAG,
            backTag = BACK_IMAGE_TAG,
        )

        assertThat(front).isEqualTo(frontImage)
        assertThat(back).isEqualTo(backImage)
    }

    @Test
    fun `getFrontAndBackImagesForCategory falls back to real product images when neither tag has a curated image`() {
        val curatedNode = Category(
            pathIdentifier = "featured|fair_trade_federation",
            name = "Fair Trade Federation",
        )
        val frontImage = Image(url = "https://cdn.faire.com/fair-trade-federation-front.jpg")
        val backImage = Image(url = "https://cdn.faire.com/fair-trade-federation-back.jpg")
        every { productImageFallbackFetcher.getFallbackFrontImage("featured|fair_trade_federation", navigationTree) } returns frontImage
        every { productImageFallbackFetcher.getFallbackBackImage("featured|fair_trade_federation", navigationTree) } returns backImage

        val (front, back) = resolver.getFrontAndBackImagesForCategory(
            navigateToCategory = curatedNode,
            navigateFromCategory = curatedNode,
            navigationTree = navigationTree,
            frontTag = SQUARE_CATEGORY_IMAGE_TAG,
            backTag = BACK_IMAGE_TAG,
        )

        assertThat(front).isEqualTo(frontImage)
        assertThat(back).isEqualTo(backImage)
    }

    @Test
    fun `getFrontAndBackImagesForCategory uses the first fallback candidate for back when front used a curated image`() {
        val frontImage = Image(url = "https://cdn.faire.com/fair-trade-federation-front.jpg", tags = listOf(SQUARE_CATEGORY_IMAGE_TAG))
        val curatedNode = Category(
            pathIdentifier = "featured|fair_trade_federation",
            name = "Fair Trade Federation",
            images = listOf(frontImage),
        )
        val fallbackImage = Image(url = "https://cdn.faire.com/fair-trade-federation-fallback.jpg")
        every { productImageFallbackFetcher.getFallbackFrontImage("featured|fair_trade_federation", navigationTree) } returns fallbackImage

        val (front, back) = resolver.getFrontAndBackImagesForCategory(
            navigateToCategory = curatedNode,
            navigateFromCategory = curatedNode,
            navigationTree = navigationTree,
            frontTag = SQUARE_CATEGORY_IMAGE_TAG,
            backTag = BACK_IMAGE_TAG,
        )

        assertThat(front).isEqualTo(frontImage)
        assertThat(back).isEqualTo(fallbackImage)
    }

    @Test
    fun `getFrontAndBackImagesForCategory falls back using the backing category's path identifier, not the nav node's`() {
        // No curated image on the backing category, so this should fall back to search — scoped to the
        // backing category (apparel|womens_apparel_2), not the "All Brands" nav node it's displayed under.
        val backingCategory = Category(pathIdentifier = "apparel|womens_apparel_2", name = "Women's Apparel")
        val allBrandsC2 = Category(pathIdentifier = "$ALL_BRANDS|apparel", name = "Apparel")
        val allBrandsC3 = Category(
            pathIdentifier = "$ALL_BRANDS|apparel|womens_apparel_2",
            name = "Women's Apparel",
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = allBrandsC3.pathIdentifier!!,
                navigationTree = navigationTree,
            )
        } returns setOf(backingCategory)
        val fallbackImage = Image(url = "https://cdn.faire.com/womens-apparel-product.jpg")
        every { productImageFallbackFetcher.getFallbackFrontImage("apparel|womens_apparel_2", navigationTree) } returns fallbackImage

        val (front, _) = resolver.getFrontAndBackImagesForCategory(
            navigateToCategory = allBrandsC3,
            navigateFromCategory = allBrandsC2,
            navigationTree = navigationTree,
            frontTag = SQUARE_CATEGORY_IMAGE_TAG,
            backTag = BACK_IMAGE_TAG,
        )

        assertThat(front).isEqualTo(fallbackImage)
    }

    @Test
    fun `getFrontAndBackImagesForCategory falls back within the node's own category when it also qualifies as a backing-image transition`() {
        // A taxonomy (type PRODUCT) node under Preorder Apparel with 2+ pipes qualifies for both
        // shouldUseImageOfCategory (type PRODUCT) and shouldUseImageOfBackingCategory (preorder apparel
        // C3+). shouldUseImageOfCategory takes priority for the curated lookup, so the fallback must
        // search the node's own category — never even resolving a backing category — not some backing
        // category that would only apply if the curated lookup had gone the other way.
        //
        // The navigation tree service is a strict (non-relaxed) mock with nothing stubbed: if the resolver
        // called it to look up a backing category, this test would fail with an unanswered-call error
        // instead of silently passing on a coincidentally-correct empty result.
        val strictNavigationTreeService = mockk<NavigationTreeService>()
        val resolverUnderTest = VisualNavCategoryTileResolver(strictNavigationTreeService, productImageFallbackFetcher)
        val navigateToCategory = Category(
            pathIdentifier = "$APPAREL_PREORDER|spring|women",
            name = "Women",
            type = PRODUCT,
        )
        val fallbackImage = Image(url = "https://cdn.faire.com/preorder-women-product.jpg")
        every {
            productImageFallbackFetcher.getFallbackFrontImage("$APPAREL_PREORDER|spring|women", navigationTree)
        } returns fallbackImage

        val (front, _) = resolverUnderTest.getFrontAndBackImagesForCategory(
            navigateToCategory = navigateToCategory,
            navigateFromCategory = null,
            navigationTree = navigationTree,
            frontTag = SQUARE_CATEGORY_IMAGE_TAG,
            backTag = BACK_IMAGE_TAG,
        )

        assertThat(front).isEqualTo(fallbackImage)
    }

    @Test
    fun `getName returns backing category name when navigating between new_arrivals subnodes (C1|new_arrivals to C1|C2|new_arrivals)`() {
        val navigateFromCategory = Category(
            pathIdentifier = "home_living|$NEW_ARRIVALS",
            name = "New Arrivals",
        )
        val navigateToCategory = Category(
            pathIdentifier = "home_living|bedroom|$NEW_ARRIVALS",
            name = "New Arrivals",
        )
        val backingCategory = Category(
            pathIdentifier = "home_living|bedroom",
            name = "Bedroom",
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                "home_living|bedroom|$NEW_ARRIVALS",
                navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getName(
            navigateToCategory = navigateToCategory,
            navigateFromCategory = navigateFromCategory,
            navigationTree = navigationTree,
        )

        assertThat(result).isEqualTo("Bedroom")
    }

    @Test
    fun `getName returns backing category name when navigating between new_products subnodes (C1|new_products to C1|C2|new_products)`() {
        val navigateFromCategory = Category(
            pathIdentifier = "apparel|$NEW_PRODUCTS",
            name = "New Products",
        )
        val navigateToCategory = Category(
            pathIdentifier = "apparel|women|$NEW_PRODUCTS",
            name = "New Products",
        )
        val backingCategory = Category(
            pathIdentifier = "apparel|women",
            name = "Women",
        )
        every {
            navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                "apparel|women|$NEW_PRODUCTS",
                navigationTree,
            )
        } returns setOf(backingCategory)

        val result = resolver.getName(
            navigateToCategory = navigateToCategory,
            navigateFromCategory = navigateFromCategory,
            navigationTree = navigationTree,
        )

        assertThat(result).isEqualTo("Women")
    }

    @Test
    fun `getName returns the node name when not navigating between new_arrivals subnodes`() {
        // Navigating from a taxonomy C1 directly to a new_arrivals C2 — not a subnode-to-subnode
        // transition, so the tile should show the node's own name (resolved from the C1 category).
        val navigateFromCategory = Category(
            pathIdentifier = "home_living",
            name = "Home & Living",
            type = Category.Type.PRODUCT,
        )
        val navigateToCategory = Category(
            pathIdentifier = "home_living|$NEW_ARRIVALS",
            name = "New Arrivals",
        )

        val result = resolver.getName(
            navigateToCategory = navigateToCategory,
            navigateFromCategory = navigateFromCategory,
            navigationTree = navigationTree,
        )

        assertThat(result).isEqualTo("New Arrivals")
    }

    private fun womenApparelWithImage(): Category = Category(
        pathIdentifier = "women|apparel_2",
        images = listOf(
            Image(url = "https://cdn.faire.com/women-apparel.jpg", tags = listOf(SQUARE_CATEGORY_IMAGE_TAG)),
        ),
    )
}
