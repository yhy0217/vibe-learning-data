package com.faire.layout.logged_out_store_type_page

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.images.ImageTags.LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG
import com.faire.layout.LayoutPriorities
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.GetSearchPageProductTilesRequest
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.taxonomy.GoogleStoreTypeCategoryMappingProvider
import com.faire.taxonomy.GoogleStoreTypeTopC1Resolver
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CANONICAL_GOOGLE_STORE_TYPE = "Clothing Boutique"
private const val LOWERCASE_GOOGLE_STORE_TYPE = "clothing boutique"
private const val STORE_TYPE_SLUG = "clothing-boutique"
private const val CAROUSEL_TITLE_KEY = "layout.logged_out_store_type_page.subcategory_carousel.title"

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageSubcategoryCarouselRecommenderTest {
    private val mappingProvider = mockk<GoogleStoreTypeCategoryMappingProvider>()
    private val topC1Resolver = mockk<GoogleStoreTypeTopC1Resolver>()
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil>()
    private val stringTranslator = mockk<StringTranslator>()
    private val slugResolver = mockk<GoogleStoreTypeSlugResolver>()

    private val recommender = LoggedOutStoreTypePageSubcategoryCarouselRecommender(
        googleStoreTypeCategoryMappingProvider = mappingProvider,
        googleStoreTypeTopC1Resolver = topC1Resolver,
        categoryCtaLinkUtil = categoryCtaLinkUtil,
        stringTranslator = stringTranslator,
        googleStoreTypeSlugResolver = slugResolver,
    )

    @Test
    fun `recommend emits a single CATEGORY_NAV_TILE_CAROUSEL placeholder at TOP for web`() {
        val calculatorContext = mockk<LayoutCalculatorContext>(relaxed = true)

        val elements = recommender.recommend(calculatorContext)

        assertThat(elements).hasSize(1)
        with(elements.single()) {
            assertThat(type).isEqualTo(LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(LayoutElement.Placement.TOP)
            assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)
            assertThat(priority).isEqualTo(LayoutPriorities.C1_TO_C2_VISUAL_NAV)
        }
    }

    @Test
    fun `updateOrRemoveElement returns null when request is not a store type page request`() {
        val context = newContext(request = GetSearchPageProductTilesRequest())

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when slug is blank`() {
        val context = newContext(request = LoggedOutStoreTypePageLayoutRequest(googleStoreTypeSlug = "  "))

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null and skips Dynamo when slug does not resolve to a real Google store type`() {
        // The compiler's setAdditionalContext leaves `loggedOutGoogleStoreType` null when the slug doesn't
        // resolve via GoogleStoreTypeSlugResolver. This recommender must short-circuit BEFORE touching the
        // GoogleStoreTypeCategoryMappingProvider so arbitrary ≤128-char crawler slugs cannot drive Redis
        // misses + Dynamo queries on this public, anonymous-shopper endpoint.
        //
        // We rely on strict-mock semantics: `mappingProvider` is not stubbed, so any call would throw and
        // fail the test. Returning null here proves the short-circuit and that the Dynamo-backed collaborator
        // was untouched.
        val context = newContext(
            request = storeTypeRequest("bogus-but-well-formed-slug"),
            loggedOutGoogleStoreType = null,
        )

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when no mapped C1 is on the navigation tree`() {
        val tree = categoryTree(c1("women", children = listOf()))
        every { topC1Resolver.findTopC1Category(CANONICAL_GOOGLE_STORE_TYPE, tree) } returns null
        val context = newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree)

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when no C2 has the curated landscape image`() {
        // Portrait imagery is no longer an accepted fallback — the carousel is horizontal and won't flex.
        val apparel = c2("women|apparel_2", "Women's Apparel", "Apparel", images = listOf(portrait("apparel")))
        val women = c1("women", children = listOf(apparel))
        val tree = categoryTree(women)
        stubTopC1(women)
        stubCategoryMapping(c1s = listOf(women), rankedC2s = listOf(apparel))
        val context = newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree)

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement returns null when no localized display name resolves`() {
        val apparel = c2("women|apparel_2", "Women's Apparel", "Apparel", images = listOf(landscape("apparel")))
        val women = c1("women", children = listOf(apparel))
        val tree = categoryTree(women)
        stubTopC1(women)
        stubCategoryMapping(c1s = listOf(women), rankedC2s = listOf(apparel))
        stubCtaLink(tree, apparel)
        every { slugResolver.findLocalizedDisplayName(STORE_TYPE_SLUG, LocaleKey.ENGLISH) } returns null
        val context = newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree)

        assertThat(recommender.updateOrRemoveElement(context, placeholder())).isNull()
    }

    @Test
    fun `updateOrRemoveElement merges tiles into placeholder with locale-aware mainText`() {
        val apparel = c2("women|apparel_2", "Women's Apparel", "Apparel", listOf(landscape("apparel")))
        val accessories = c2("women|accessories_2", "Women's Accessories", "Accessories", listOf(landscape("accessories")))
        val footwear = c2("women|footwear_2", "Women's Footwear", "Footwear", listOf(landscape("footwear")))
        val women = c1("women", children = listOf(apparel, footwear, accessories))
        val tree = categoryTree(women)

        stubTopC1(women)
        stubCategoryMapping(c1s = listOf(women), rankedC2s = listOf(accessories, apparel))
        val accessoriesCtaLink = stubCtaLink(tree, accessories)
        stubCtaLink(tree, apparel)
        stubCtaLink(tree, footwear)
        every { slugResolver.findLocalizedDisplayName(STORE_TYPE_SLUG, LocaleKey.FRENCH) } returns
            "Boutique de vêtements"
        every {
            stringTranslator.get(CAROUSEL_TITLE_KEY, mapOf("storeTypeName" to "boutique de vêtements"))
        } returns "Achetez des produits pour votre boutique de vêtements"
        val placeholder = placeholder().copy(
            displayPage = LayoutElement.DisplayPage.LOGGED_OUT_STORE_TYPE_PAGE,
            identifier = "GLOBAL",
            recommenderClassName = "TestRecommender",
        )

        val result = recommender.updateOrRemoveElement(
            newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree, localeKey = LocaleKey.FRENCH),
            placeholder,
        )!!

        with(result) {
            // Compiler-set fields preserved
            assertThat(displayPage).isEqualTo(LayoutElement.DisplayPage.LOGGED_OUT_STORE_TYPE_PAGE)
            assertThat(identifier).isEqualTo("GLOBAL")
            assertThat(recommenderClassName).isEqualTo("TestRecommender")
            // Carousel-specific content
            assertThat(type).isEqualTo(LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(LayoutElement.Placement.TOP)
            assertThat(platform).isEqualTo(LayoutElement.Platform.WEB)
            // categoryPageIdentifier is the resolved canonical path identifier, not the nav path.
            assertThat(categoryPageIdentifier).isEqualTo("women")
            assertThat(secondaryIdentifier).isEqualTo(STORE_TYPE_SLUG)
            assertThat(mainText).isEqualTo("Achetez des produits pour votre boutique de vêtements")
            assertThat(onClickEventName)
                .isEqualTo(OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_SUBCATEGORY_CAROUSEL)
            assertThat(tokens).containsExactly(
                accessories.pathIdentifier!!,
                apparel.pathIdentifier!!,
                footwear.pathIdentifier!!,
            )
        }

        val firstTile = result.layoutElementData.first().categoryTile!!
        with(firstTile) {
            assertThat(name).isEqualTo(accessories.name)
            assertThat(urlId).isEqualTo(accessories.urlId)
            assertThat(ctaLink).isEqualTo(accessoriesCtaLink)
            assertThat(image).isEqualTo(accessories.images.single())
            // Without this variant SDUIImageTileConverter defaults to PORTRAIT_TILE on web, which renders
            // the curated landscape image in the wrong style. RECTANGLE_WITH_ROUNDED_CORNERS maps to
            // LANDSCAPE_IMAGE_CUTOUT — the horizontal landscape variant this surface needs.
            assertThat(variant).isEqualTo(CategoryTile.CategoryTileVariant.RECTANGLE_WITH_ROUNDED_CORNERS)
        }
    }

    @Test
    fun `updateOrRemoveElement caps tiles by valid count not raw C2 count`() {
        // First ranked C2 has no imagery and should be skipped; the remaining 6 valid C2s fill the cap.
        val invalid = c2("women|missing_imagery", "Missing", "Missing", images = listOf())
        val validC2s = (1..6).map { i ->
            c2("women|cat$i", "Cat $i", "Cat$i", images = listOf(landscape("cat$i")))
        }
        val women = c1("women", children = listOf(invalid) + validC2s)
        val tree = categoryTree(women)

        stubTopC1(women)
        stubCategoryMapping(c1s = listOf(women), rankedC2s = listOf(invalid))
        for (validC2 in validC2s) { stubCtaLink(tree, validC2) }
        stubEnglishTitle()

        val result = recommender.updateOrRemoveElement(
            newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree),
            placeholder(),
        )!!

        assertThat(result.tokens).containsExactlyElementsOf(validC2s.map { it.pathIdentifier!! })
    }

    @Test
    fun `updateOrRemoveElement skips C2s with only portrait imagery and picks the curated landscape when both exist`() {
        // C2 carrying both a curated landscape and a portrait must render the curated landscape; another C2
        // with only portrait must be dropped entirely (the component does not flex to portrait).
        val apparelLandscape = landscape("apparel")
        // Image-list order intentionally puts portrait first to confirm tag priority isn't order-dependent.
        val apparel = c2("women|apparel_2", "Women's Apparel", "Apparel", listOf(portrait("apparel"), apparelLandscape))
        val footwearOnlyPortrait = c2("women|footwear_2", "Women's Footwear", "Footwear", listOf(portrait("footwear")))
        val women = c1("women", children = listOf(apparel, footwearOnlyPortrait))
        val tree = categoryTree(women)

        stubTopC1(women)
        stubCategoryMapping(c1s = listOf(women), rankedC2s = listOf(apparel, footwearOnlyPortrait))
        stubCtaLink(tree, apparel)
        stubEnglishTitle()

        val result = recommender.updateOrRemoveElement(
            newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree),
            placeholder(),
        )!!

        assertThat(result.tokens).containsExactly(apparel.pathIdentifier!!)
        assertThat(result.layoutElementData.single().categoryTile!!.image).isEqualTo(apparelLandscape)
    }

    @Test
    fun `updateOrRemoveElement backfills from other mapped C1s when the top C1 cannot fill the carousel`() {
        val womenC2s = listOf(
            c2("women|apparel_2", "Women's Apparel", "Apparel", listOf(landscape("apparel"))),
            c2("women|footwear_2", "Women's Footwear", "Footwear", listOf(landscape("footwear"))),
            c2("women|accessories_2", "Women's Accessories", "Accessories", listOf(landscape("accessories"))),
        )
        val women = c1("women", children = womenC2s)
        val homeC2s = listOf(
            c2("home_decor|candles", "Candles", "Candles", listOf(landscape("candles"))),
            c2("home_decor|wall_art", "Wall Art", "WallArt", listOf(landscape("wall-art"))),
            c2("home_decor|vases", "Vases", "Vases", listOf(landscape("vases"))),
        )
        val home = c1("home_decor", children = homeC2s)
        val tree = categoryTree(women, home)

        stubTopC1(women)
        stubCategoryMapping(c1s = listOf(women, home))
        (womenC2s + homeC2s).forEach { stubCtaLink(tree, it) }
        val vasesCtaLink = stubCtaLink(tree, homeC2s.last())
        stubEnglishTitle()

        val result = recommender.updateOrRemoveElement(
            newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree),
            placeholder(),
        )!!

        assertThat(result.tokens).containsExactlyElementsOf(
            (womenC2s + homeC2s).map { it.pathIdentifier!! },
        )
        // The carousel keeps its top-C1 framing even when backfilled tiles span other C1s; the
        // backfilled tiles navigate through their own ctaLinks (rooted at home_decor, not women).
        assertThat(result.categoryPageIdentifier).isEqualTo("women")
        assertThat(result.layoutElementData.last().categoryTile!!.ctaLink).isEqualTo(vasesCtaLink)
    }

    @Test
    fun `updateOrRemoveElement drops backfill candidates without curated landscape imagery`() {
        val womenC2s = listOf(
            c2("women|apparel_2", "Women's Apparel", "Apparel", listOf(landscape("apparel"))),
            c2("women|footwear_2", "Women's Footwear", "Footwear", listOf(landscape("footwear"))),
            c2("women|accessories_2", "Women's Accessories", "Accessories", listOf(landscape("accessories"))),
        )
        val women = c1("women", children = womenC2s)
        val home = c1(
            "home_decor",
            children = listOf(c2("home_decor|candles", "Candles", "Candles", images = listOf())),
        )
        val tree = categoryTree(women, home)

        stubTopC1(women)
        stubCategoryMapping(c1s = listOf(women, home))
        for (womenC2 in womenC2s) { stubCtaLink(tree, womenC2) }
        stubEnglishTitle()

        val result = recommender.updateOrRemoveElement(
            newContext(request = storeTypeRequest(STORE_TYPE_SLUG), navigationTree = tree),
            placeholder(),
        )!!

        // Backfill is best-effort: image-less candidates are dropped rather than rendered, and the
        // carousel still renders with fewer than SOFT_MIN_C2_TILES tiles.
        assertThat(result.tokens).containsExactlyElementsOf(womenC2s.map { it.pathIdentifier!! })
    }

    private fun newContext(
        request: Message<*, *>,
        navigationTree: CategoryTree = categoryTree(),
        localeKey: LocaleKey = LocaleKey.ENGLISH,
        loggedOutGoogleStoreType: String? = CANONICAL_GOOGLE_STORE_TYPE,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.request } returns request
        every { context.navigationTree } returns navigationTree
        every { context.localeKey } returns localeKey
        every { context.loggedOutGoogleStoreType } returns loggedOutGoogleStoreType
        return context
    }

    private fun placeholder(): LayoutElement {
        return LayoutElement(
            type = LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL,
            placement = LayoutElement.Placement.TOP,
            platform = LayoutElement.Platform.WEB,
        )
    }

    private fun storeTypeRequest(slug: String): LoggedOutStoreTypePageLayoutRequest {
        return LoggedOutStoreTypePageLayoutRequest(googleStoreTypeSlug = slug)
    }

    private fun categoryTree(vararg c1s: Category): CategoryTree {
        return CategoryTree(
            localeKey = LocaleKey.ENGLISH,
            generalCategories = c1s.toList(),
            personalizedCategoriesProvider = { listOf() },
            name = "test-tree",
        )
    }

    private fun stubTopC1(topC1: Category) {
        every { topC1Resolver.findTopC1Category(CANONICAL_GOOGLE_STORE_TYPE, any()) } returns topC1
    }

    /** Stubs the Dynamo mapping with each category's own urlId (the real on-disk shape). */
    private fun stubCategoryMapping(c1s: List<Category>, rankedC2s: List<Category> = listOf()) {
        every { mappingProvider.getAllCategoriesForStoreType(CANONICAL_GOOGLE_STORE_TYPE) } returns buildMap {
            put("C1", c1s.map { it.urlId!! })
            if (rankedC2s.isNotEmpty()) {
                put("C2", rankedC2s.map { it.urlId!! })
            }
        }
    }

    /** Stubs the CTA link for [c2] using the real path categories from [tree]; returns the relative link. */
    private fun stubCtaLink(tree: CategoryTree, c2: Category): String {
        val pathCategories = tree.findPathCategoriesByPathIdentifier(c2.pathIdentifier!!)
        val relativeLink = "/category/" + pathCategories.joinToString("/") { it.urlId.orEmpty() }
        every { categoryCtaLinkUtil.getCtaLinkUrl(pathCategories, null) } returns "https://faire.com$relativeLink".toHttpUrl()
        return relativeLink
    }

    private fun stubEnglishTitle() {
        every { slugResolver.findLocalizedDisplayName(STORE_TYPE_SLUG, LocaleKey.ENGLISH) } returns
            CANONICAL_GOOGLE_STORE_TYPE
        every {
            stringTranslator.get(CAROUSEL_TITLE_KEY, mapOf("storeTypeName" to LOWERCASE_GOOGLE_STORE_TYPE))
        } returns "Shop products for your $LOWERCASE_GOOGLE_STORE_TYPE"
    }

    private fun c1(pathIdentifier: String, children: List<Category>): Category {
        return Category(
            pathIdentifier = pathIdentifier,
            name = pathIdentifier.replaceFirstChar { it.titlecaseChar() },
            urlId = pathIdentifier.replaceFirstChar { it.titlecaseChar() },
            treeLevel = 1,
            subCategories = children,
        )
    }

    private fun c2(pathIdentifier: String, uniqueDisplayName: String, urlId: String, images: List<Image>): Category {
        return Category(
            pathIdentifier = pathIdentifier,
            name = uniqueDisplayName,
            uniqueDisplayName = uniqueDisplayName,
            urlId = urlId,
            treeLevel = 2,
            images = images,
        )
    }

    private fun landscape(seed: String): Image {
        return Image(
            url = "https://cdn.faire.com/$seed-landscape.jpg",
            altText = seed,
            tags = listOf(CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG),
        )
    }

    private fun portrait(seed: String): Image {
        return Image(
            url = "https://cdn.faire.com/$seed-portrait.jpg",
            altText = seed,
            tags = listOf(LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG),
        )
    }
}
