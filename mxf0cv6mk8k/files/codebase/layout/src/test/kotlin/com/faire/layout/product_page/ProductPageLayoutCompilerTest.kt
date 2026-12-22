package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.SessionData
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.SourceComponentMap
import com.faire.layout_compiler.page_template.TemplateSection
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.BrandPageSearchContext
import com.faire.proto.data.ProductPageLayoutRequest
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_123"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageLayoutCompilerTest {
    private val contextResolver = mockk<ProductPageCompilerContextResolver>()

    private val compiler = ProductPageLayoutCompiler(
        settings = mockk(),
        contextResolver = contextResolver,
        sessionDataProvider = mockk(),
    )

    @BeforeEach
    fun setUp() {
        every { contextResolver.resolve(any(), any()) } answers { firstArg<LayoutCompilerContext>() }
    }

    @Test
    fun `carries a valid search context into the compile context request`() {
        val searchContext = BrandPageSearchContext(query = "candles")

        val request = compiledRequest(
            ProductPageLayoutRequest(productToken = PRODUCT_TOKEN, brandPageSearchContext = searchContext),
        )

        assertThat(request.brandPageSearchContext).isEqualTo(searchContext)
    }

    @Test
    fun `carries the validated search context into the compile context request`() {
        val request = compiledRequest(
            ProductPageLayoutRequest(
                productToken = PRODUCT_TOKEN,
                brandPageSearchContext = BrandPageSearchContext(
                    query = "  candles ",
                    filterKeys = listOf("category:Home Decor", "insider:true"),
                ),
            ),
        )

        with(request.brandPageSearchContext!!) {
            assertThat(query).isEqualTo("candles")
            assertThat(filterKeys).containsExactly("category:Home Decor", "insider:true")
        }
    }

    @Test
    fun `drops an invalid search context and keeps the rest of the request`() {
        val request = compiledRequest(
            ProductPageLayoutRequest(
                productToken = PRODUCT_TOKEN,
                parentImpressionId = "impression-id",
                brandPageSearchContext = BrandPageSearchContext(query = "a".repeat(201)),
            ),
        )

        with(request) {
            assertThat(brandPageSearchContext).isNull()
            assertThat(productToken).isEqualTo(PRODUCT_TOKEN)
            assertThat(parentImpressionId).isEqualTo("impression-id")
        }
    }

    @Test
    fun `leaves a request without search context unchanged`() {
        val original = ProductPageLayoutRequest(productToken = PRODUCT_TOKEN, isSDUI = true)

        assertThat(compiledRequest(original)).isEqualTo(original)
    }

    @Test
    fun `places continue your search directly above the mini shop`() {
        val template = compiler.getPageTemplate(LoggedOutLayoutCompilerContext())
        val sources = template.config as ProductPageRecommenderSource

        val groupSources = (template.sectionsBuilder(SourceComponentMap.empty()).single() as TemplateSection.Stack)
            .componentGroups
            .map { it.source }

        assertThat(groupSources).containsExactly(
            sources.sduiContinueYourBrandPageSearch,
            sources.sduiMiniShop,
            sources.sduiProductAttributes,
            sources.sduiReviews,
            sources.sduiStandaloneCompareFlare,
            sources.sduiExplorePreorders,
            sources.explore,
        )
    }

    private fun compiledRequest(request: ProductPageLayoutRequest): ProductPageLayoutRequest {
        val context = UnimplementedLayoutCompilerContext()
            .setIdentifier(PRODUCT_TOKEN)
            .setRequest(request)

        return compiler.setAdditionalContext(context = context, request = request)
            .typedRequest<ProductPageLayoutRequest>()!!
    }

    private class LoggedOutLayoutCompilerContext : UnimplementedLayoutCompilerContext() {
        override val sessionData: SessionData = FakeLoggedOutSessionData
    }
}
