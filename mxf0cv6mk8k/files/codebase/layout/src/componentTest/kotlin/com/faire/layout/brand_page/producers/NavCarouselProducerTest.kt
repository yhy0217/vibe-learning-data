package com.faire.layout.brand_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.brand_page.BrandPageNavigationFetcher
import com.faire.layout.brand_page.producers.GatesProducer.BrandPageGridGates
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.services.BrandPageNavigationNode
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PRODUCT_RESULTS
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.layout.services.NavigationSection
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.proto.data.Image
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_PAGE_URL: HttpUrl = "https://www.faire.com/brand/b_test".toHttpUrl()

@TagProductArea(ProductArea.BRAND_PAGE)
internal class NavCarouselProducerTest {
    private val brandPageNavigationFetcher = mockk<BrandPageNavigationFetcher>()
    private val navigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val urlFactory = mockk<UrlFactory> {
        every { brandPage(any<Token<BRAND>>()) } returns BRAND_PAGE_URL
    }
    private val requestInformation = mockk<RequestInformation> {
        every { isMobileApp } returns false
    }
    private val producer = NavCarouselProducer(
        brandPageNavigationFetcher = brandPageNavigationFetcher,
        navigationLinkResolver = navigationLinkResolver,
    )
    private val brandToken = Token.generate<BRAND>()

    init {
        every { navigationLinkResolver.resolveLink(any()) } answers { firstArg<HttpUrl>().toString() }
    }

    @Test
    fun `returns null when the gate is closed`() {
        val result = producer.produces(
            gates = BrandPageGridGates(showNavCarousel = false),
            brandToken = brandToken,
            requestInformation = requestInformation,
            urlFactory = urlFactory,
            requestId = "req-id",
        )

        assertThat(result.component).isNull()
    }

    @Test
    fun `composes a carousel with a square image tile when the gate is open`() {
        every {
            brandPageNavigationFetcher.getNavigation(
                brandToken = brandToken,
                clientSize = SearchMakerProductsRequest.ClientSize.MOBILE,
                selectedCategoryKey = null,
                query = null,
            )
        } returns navigationResponseWithShortcut()

        val result = producer.produces(
            gates = BrandPageGridGates(showNavCarousel = true),
            brandToken = brandToken,
            requestInformation = requestInformation,
            urlFactory = urlFactory,
            requestId = "req-id",
        )

        val tile = result.component!!.carouselComponent!!.tiles!!.single()!!
        assertThat(tile.imageTile).isNull()
        val squareImageTile = tile.squareImageTile
        assertThat(squareImageTile).isNotNull()
        assertThat(squareImageTile!!.label).isEqualTo("Home decor")
        with(squareImageTile.textLabel!!) {
            assertThat(textJustification).isEqualTo(TextJustification.CENTER)
            val segment = slateTextSegments.single()
            assertThat(segment.content).isEqualTo("Home decor")
            assertThat(segment.type).isEqualTo(TextStyleType.PARAGRAPH)
            assertThat(segment.decorators).containsExactly(TextDecorator.EMPHASIS)
        }
    }

    private fun navigationResponseWithShortcut(): GetBrandCategoryNavigationResponse {
        return GetBrandCategoryNavigationResponse(
            sections = listOf(
                NavigationSection(
                    displayName = "Categories",
                    sectionType = SectionType.AVAILABLE_TO_SHIP,
                    nodes = listOf(
                        BrandPageNavigationNode(
                            key = "category:homedecor",
                            displayName = "Home decor",
                            nodeType = PRODUCT_RESULTS,
                            renderAsShortcut = true,
                            image = Image(
                                url = "https://faire.com/square.jpg",
                                width = 56,
                                height = 56,
                                type = Image.Type.MOBILE,
                            ),
                        ),
                    ),
                ),
            ),
            shouldShowVerticalImage = false,
        )
    }
}
