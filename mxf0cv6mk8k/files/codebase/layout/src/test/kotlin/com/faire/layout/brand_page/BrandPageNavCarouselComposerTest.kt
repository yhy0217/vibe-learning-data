package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.services.BrandPageNavigationNode
import com.faire.layout.services.BrandPageNavigationNode.NodeType.ABOUT
import com.faire.layout.services.BrandPageNavigationNode.NodeType.COLLECTIONS
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PREVIOUSLY_ORDERED
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PRODUCT_RESULTS
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.layout.services.NavigationSection
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.SquareImageTile
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val ALL_PRODUCTS_KEY = "category:All Products"
private const val BESTSELLERS_KEY = "category:Bestsellers"
private const val NEW_ARRIVALS_KEY = "category:New Arrivals"
private const val COLLECTIONS_KEY = "collections"
private const val PREVIOUSLY_ORDERED_KEY = "previously_ordered"
private const val ABOUT_KEY = "about"
private const val PREORDER_KEY = "category:preorder:fall_2026"
private const val ATS_CATEGORY_KEY = "category:homedecor"
private const val ATS_CATEGORY_NAME = "Home decor"
private const val SECOND_ATS_CATEGORY_KEY = "category:food|chocolate"
private const val IMAGE_URL = "https://faire.com/square.jpg"
private const val EXISTING_OPTIMIZED_URL =
    "https://faire.com/square.jpg?bg-color=FFFFFF&canvas=1:1&fit=bounds&format=jpg"
private const val PORTRAIT_UNTAGGED_OPTIMIZED_URL =
    "https://faire.com/square.jpg?format=jpg"
private const val PORTRAIT_PAD_OPTIMIZED_URL =
    "https://faire.com/square.jpg?bg-color=FFFFFF&canvas=3:4&fit=bounds&format=jpg"
private const val MANUAL_3X4_CROP_TAG =
    "manual_image_crop_3x4:{\"x\":150,\"y\":250,\"width\":900,\"height\":1200}"
private const val CURATED_PORTRAIT_CROP_OPTIMIZED_URL =
    "https://faire.com/square.jpg?format=jpg&precrop=900,1200,x150,y250,safe"
private val BRAND_TOKEN = Token.generate<BRAND>()
private val BASE_URL: HttpUrl = "https://www.faire.com/brand/b_test".toHttpUrl()

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageNavCarouselComposerTest {
    private val urlFactory = mockk<UrlFactory> {
        every { brandPage(any<Token<BRAND>>()) } returns BASE_URL
    }
    private val navigationLinkResolver = mockk<SDUINavigationLinkResolver> {
        every { resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
    }

    @Test
    fun `keeps only shortcut nodes and drops non-shortcut nodes`() {
        val response = responseOf(
            node(ALL_PRODUCTS_KEY, "All Products", renderAsShortcut = false),
            node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true),
            node(SECOND_ATS_CATEGORY_KEY, "Chocolate", renderAsShortcut = true),
        )

        val tiles = compose(response)!!.carouselComponent!!.tiles

        assertThat(tiles.map { it.loggingData?.instanceIdentifier })
            .containsExactly(ATS_CATEGORY_KEY, SECOND_ATS_CATEGORY_KEY)
        assertThat(tiles.map { it.loggingData?.tilePosition }).containsExactly(1, 2)
    }

    @Test
    fun `drops featured shortcuts and keeps only category shortcuts`() {
        val response = responseOfSections(
            section(
                SectionType.FEATURED,
                node(ALL_PRODUCTS_KEY, "All Products", renderAsShortcut = false),
                node(PREVIOUSLY_ORDERED_KEY, "Previously Ordered", renderAsShortcut = true, nodeType = PREVIOUSLY_ORDERED),
                node(COLLECTIONS_KEY, "Collections", renderAsShortcut = true, nodeType = COLLECTIONS),
                node(BESTSELLERS_KEY, "Bestsellers", renderAsShortcut = true),
                node(NEW_ARRIVALS_KEY, "New", renderAsShortcut = true),
                node(ABOUT_KEY, "About", renderAsShortcut = false, nodeType = ABOUT),
            ),
            section(SectionType.AVAILABLE_TO_SHIP, node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true)),
        )

        val tile = compose(response)!!.carouselComponent!!.tiles.single()

        with(tile.loggingData!!) {
            assertThat(instanceIdentifier).isEqualTo(ATS_CATEGORY_KEY)
            assertThat(tilePosition).isEqualTo(1)
        }
    }

    @Test
    fun `returns null when only featured shortcuts are present`() {
        val response = responseOfSections(
            section(
                SectionType.FEATURED,
                node(BESTSELLERS_KEY, "Bestsellers", renderAsShortcut = true),
                node(COLLECTIONS_KEY, "Collections", renderAsShortcut = true, nodeType = COLLECTIONS),
                node(PREVIOUSLY_ORDERED_KEY, "Previously Ordered", renderAsShortcut = true, nodeType = PREVIOUSLY_ORDERED),
            ),
        )

        assertThat(compose(response)).isNull()
    }

    @Test
    fun `drops shortcuts from sections without a category section type`() {
        val response = responseOfSections(
            section(SectionType.SECTION_TYPE_UNKNOWN, node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true)),
            section(sectionType = null, node(SECOND_ATS_CATEGORY_KEY, "Chocolate", renderAsShortcut = true)),
        )

        assertThat(compose(response)).isNull()
    }

    @Test
    fun `renders each shortcut as a SquareImageTile with a SQUARE aspect ratio`() {
        val response = responseOf(node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true))

        val tile = compose(response)!!.carouselComponent!!.tiles.single()

        assertThat(tile.imageTile).isNull()
        val squareImageTile = tile.squareImageTile
        assertThat(squareImageTile).isNotNull()
        assertThat(squareImageTile!!.label).isEqualTo(ATS_CATEGORY_NAME)
        assertThat(squareImageTile.aspectRatio).isEqualTo(SquareImageTile.AspectRatio.SQUARE)
        assertThat(squareImageTile.image).isNotNull()
        val textLabel = squareImageTile.textLabel
        assertThat(textLabel).isNotNull()
        assertThat(textLabel!!.textJustification).isEqualTo(TextJustification.CENTER)
        with(textLabel.slateTextSegments.single()) {
            assertThat(content).isEqualTo(ATS_CATEGORY_NAME)
            assertThat(type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(decorators).containsExactly(TextDecorator.EMPHASIS)
        }
        with(navigateLink(tile)) {
            assertThat(encodedPath).isEqualTo("/brand/b_test")
            assertThat(queryParameter("filters")).isEqualTo(ATS_CATEGORY_KEY)
            assertThat(queryParameter("scrollToGrid")).isEqualTo("true")
            assertThat(queryParameter("fc")).isEqualTo("true")
        }
    }

    @Test
    fun `renders SquareImageTile captions as LABEL on mobile apps`() {
        val response = responseOf(node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true))

        val tile = compose(
            response,
            isMobileApp = true,
        )!!.carouselComponent!!.tiles.single()

        with(tile.squareImageTile!!.textLabel!!.slateTextSegments.single()) {
            assertThat(content).isEqualTo(ATS_CATEGORY_NAME)
            assertThat(type).isEqualTo(TextStyleType.LABEL)
            assertThat(decorators).containsExactly(TextDecorator.EMPHASIS)
        }
    }

    @Test
    fun `renders a PORTRAIT SquareImageTile when vertical imagery is requested`() {
        val response = responseOf(
            node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true),
            shouldShowVerticalImage = true,
        )

        val tile = compose(response)!!.carouselComponent!!.tiles.single()

        assertThat(tile.squareImageTile?.aspectRatio).isEqualTo(SquareImageTile.AspectRatio.PORTRAIT)
        val textLabel = tile.squareImageTile!!.textLabel
        assertThat(textLabel).isNotNull()
        assertThat(textLabel!!.textJustification).isEqualTo(TextJustification.START)
        with(textLabel.slateTextSegments.single()) {
            assertThat(content).isEqualTo(ATS_CATEGORY_NAME)
            assertThat(type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(decorators).isEmpty()
        }
    }

    @Test
    fun `builds a filters link for preorder-season shortcuts`() {
        val response = responseOfSections(
            section(SectionType.PREORDER, node(PREORDER_KEY, "Fall 2026", renderAsShortcut = true)),
        )

        val link = navigateLink(compose(response)!!.carouselComponent!!.tiles.single())

        assertThat(link.queryParameter("filters")).isEqualTo(PREORDER_KEY)
        assertThat(link.queryParameter("cat")).isNull()
    }

    @Test
    fun `rewrites portrait tile optimizedUrl via to3x4Image and leaves url unchanged`() {
        val response = responseOf(
            node(
                ATS_CATEGORY_KEY,
                ATS_CATEGORY_NAME,
                renderAsShortcut = true,
                image = Image(
                    url = IMAGE_URL,
                    optimizedUrl = EXISTING_OPTIMIZED_URL,
                    width = 56,
                    height = 56,
                    type = Image.Type.MOBILE,
                ),
            ),
            shouldShowVerticalImage = true,
        )

        val image = compose(response)!!.carouselComponent!!.tiles.single().squareImageTile!!.image!!

        assertThat(image.url).isEqualTo(IMAGE_URL)
        assertThat(image.optimizedUrl).isEqualTo(PORTRAIT_UNTAGGED_OPTIMIZED_URL)
    }

    @Test
    fun `keeps curated 3x4 crop in portrait tile optimizedUrl when image has a manual crop tag`() {
        val response = responseOf(
            node(
                ATS_CATEGORY_KEY,
                ATS_CATEGORY_NAME,
                renderAsShortcut = true,
                image = Image(
                    url = IMAGE_URL,
                    optimizedUrl = EXISTING_OPTIMIZED_URL,
                    width = 56,
                    height = 56,
                    type = Image.Type.MOBILE,
                    tags = listOf(MANUAL_3X4_CROP_TAG),
                ),
            ),
            shouldShowVerticalImage = true,
        )

        val image = compose(response)!!.carouselComponent!!.tiles.single().squareImageTile!!.image!!

        assertThat(image.url).isEqualTo(IMAGE_URL)
        assertThat(image.optimizedUrl).isEqualTo(CURATED_PORTRAIT_CROP_OPTIMIZED_URL)
    }

    @Test
    fun `uses shared to3x4Image path for cloudinary_crop_pad portrait tiles`() {
        val response = responseOf(
            node(
                ATS_CATEGORY_KEY,
                ATS_CATEGORY_NAME,
                renderAsShortcut = true,
                image = Image(
                    url = IMAGE_URL,
                    optimizedUrl = EXISTING_OPTIMIZED_URL,
                    width = 56,
                    height = 56,
                    type = Image.Type.MOBILE,
                    tags = listOf("cloudinary_crop_pad"),
                ),
            ),
            shouldShowVerticalImage = true,
        )

        val image = compose(response)!!.carouselComponent!!.tiles.single().squareImageTile!!.image!!

        assertThat(image.url).isEqualTo(IMAGE_URL)
        assertThat(image.optimizedUrl).isEqualTo(PORTRAIT_PAD_OPTIMIZED_URL)
    }

    @Test
    fun `leaves square tile optimizedUrl untouched`() {
        val response = responseOf(
            node(
                ATS_CATEGORY_KEY,
                ATS_CATEGORY_NAME,
                renderAsShortcut = true,
                image = Image(
                    url = IMAGE_URL,
                    optimizedUrl = EXISTING_OPTIMIZED_URL,
                    width = 56,
                    height = 56,
                    type = Image.Type.MOBILE,
                ),
            ),
            shouldShowVerticalImage = false,
        )

        val image = compose(response)!!.carouselComponent!!.tiles.single().squareImageTile!!.image!!

        assertThat(image.url).isEqualTo(IMAGE_URL)
        assertThat(image.optimizedUrl).isEqualTo(EXISTING_OPTIMIZED_URL)
    }

    @Test
    fun `sets fractional tile width for web clients`() {
        val response = responseOf(node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true))

        val tilesPerSlide = compose(response)!!.carouselComponent!!.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide!!

        with(tilesPerSlide) {
            assertThat(mobileAndAbove).isEqualTo(3.5f)
            assertThat(tabletAndAbove).isEqualTo(5f)
            assertThat(desktopAndAbove).isEqualTo(7f)
            assertThat(xLargeAndAbove).isEqualTo(8f)
        }
    }

    @Test
    fun `sets fractional tile width for mobile app clients`() {
        val response = responseOf(node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true))

        val tilesPerSlide = compose(response, isMobileApp = true)!!
            .carouselComponent!!.style!!.tileWidth!!.fractional!!.responsiveTilesPerSlide!!

        assertThat(tilesPerSlide.mobileAndAbove).isEqualTo(3.5f)
    }

    @Test
    fun `drops a shortcut node missing an image`() {
        val response = responseOf(node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true, image = null))

        assertThat(compose(response)).isNull()
    }

    @Test
    fun `drops a shortcut node missing a display name`() {
        val response = responseOf(node(ATS_CATEGORY_KEY, displayName = null, renderAsShortcut = true))

        assertThat(compose(response)).isNull()
    }

    @Test
    fun `returns null when there are no shortcut nodes`() {
        val response = responseOf(node(ALL_PRODUCTS_KEY, "All Products", renderAsShortcut = false))

        assertThat(compose(response)).isNull()
    }

    @Test
    fun `returns null when the response has no sections`() {
        assertThat(compose(GetBrandCategoryNavigationResponse())).isNull()
    }

    @Test
    fun `appends category-filter-click logging after navigate for preorder and available-to-ship shortcuts`() {
        val response = responseOfSections(
            section(SectionType.PREORDER, node(PREORDER_KEY, "Fall 2026", renderAsShortcut = true)),
            section(SectionType.AVAILABLE_TO_SHIP, node(ATS_CATEGORY_KEY, ATS_CATEGORY_NAME, renderAsShortcut = true)),
        )

        val tiles = compose(response)!!.carouselComponent!!.tiles

        assertThat(tiles.map { it.loggingData!!.instanceIdentifier }).containsExactly(PREORDER_KEY, ATS_CATEGORY_KEY)
        for (tile in tiles) {
            val key = tile.loggingData!!.instanceIdentifier
            assertThat(tile.onClick).hasSize(2)
            assertThat(tile.onClick.first().navigate).isNotNull()
            assertThat(navigateLink(tile).queryParameter("filters")).isEqualTo(key)
            with(clickLogEvent(tile)) {
                assertThat(eventName).isEqualTo(BrandPageNavCarouselAnalytics.CATEGORY_FILTER_CLICK_EVENT)
                assertThat(parameters).containsExactly(
                    BRAND_TOKEN.id,
                    key,
                    BrandPageNavCarouselAnalytics.SOURCE_SHORTCUT,
                )
            }
        }
    }

    private fun compose(
        response: GetBrandCategoryNavigationResponse,
        isMobileApp: Boolean = false,
    ): Component? = BrandPageNavCarouselComposer.compose(
        response = response,
        brandToken = BRAND_TOKEN,
        urlFactory = urlFactory,
        navigationLinkResolver = navigationLinkResolver,
        isMobileApp = isMobileApp,
        requestId = "test-request",
    )

    private fun responseOf(
        vararg nodes: BrandPageNavigationNode,
        shouldShowVerticalImage: Boolean = false,
    ): GetBrandCategoryNavigationResponse = responseOfSections(
        section(SectionType.AVAILABLE_TO_SHIP, *nodes),
        shouldShowVerticalImage = shouldShowVerticalImage,
    )

    private fun responseOfSections(
        vararg sections: NavigationSection,
        shouldShowVerticalImage: Boolean = false,
    ): GetBrandCategoryNavigationResponse =
        GetBrandCategoryNavigationResponse(
            sections = sections.toList(),
            shouldShowVerticalImage = shouldShowVerticalImage,
        )

    private fun section(sectionType: SectionType?, vararg nodes: BrandPageNavigationNode): NavigationSection =
        NavigationSection(
            displayName = "Section",
            sectionType = sectionType,
            nodes = nodes.toList(),
        )

    private fun navigateLink(tile: Tile): HttpUrl =
        tile.onClick.single { it.navigate != null }.navigate!!.link!!.toHttpUrl()

    private fun clickLogEvent(tile: Tile): LoggingAction =
        tile.onClick.single { it.logEvent != null }.logEvent!!

    private fun node(
        key: String,
        displayName: String? = "Display",
        renderAsShortcut: Boolean,
        nodeType: BrandPageNavigationNode.NodeType = PRODUCT_RESULTS,
        image: Image? = Image(url = IMAGE_URL, width = 56, height = 56, type = Image.Type.MOBILE),
    ): BrandPageNavigationNode = BrandPageNavigationNode(
        key = key,
        displayName = displayName,
        nodeType = nodeType,
        renderAsShortcut = renderAsShortcut,
        image = image,
    )
}
