package com.faire.layout.see_more.recommenders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.ProductForEnrichment
import com.faire.layout.badges.LayoutPreviouslyOrderedProductsFetcher
import com.faire.layout.homepage.SeeMoreLayoutRecommenderUtils
import com.faire.layout.see_more.SeeMoreProductGridBuilder
import com.faire.layout.see_more.SeeMoreSduiData
import com.faire.layout.stores_like_yours.StoresLikeYoursModuleData
import com.faire.layout.stores_like_yours.StoresLikeYoursProductSelector
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val COMPONENT_NAME = "see_more_test"
private const val TITLE_KEY = "layout.api.test.title"

@TagProductArea(ProductArea.SEE_MORE_PAGE)
internal class StoresLikeYoursSeeMoreDataResolverTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val context = mockk<LayoutCompilerContext> {
        every { this@mockk.sessionData } returns this@StoresLikeYoursSeeMoreDataResolverTest.sessionData
        every { displayPage } returns LayoutElement.DisplayPage.SEE_MORE_PAGE
    }
    private val moduleData = mockk<StoresLikeYoursModuleData> {
        every { isInTreatment(sessionData) } returns true
    }
    private val utils = SeeMoreLayoutRecommenderUtils(
        maxNumberOfTokensInCarousel = 5,
        maxNumberOfTokensInSeeMorePage = 5,
        minNumberOfTokensInSeeMorePage = 3,
    )
    private val gridBuilder = mockk<SeeMoreProductGridBuilder>()
    private val stringTranslator = mockk<StringTranslator>()
    private val previouslyOrderedProductsFetcher = mockk<LayoutPreviouslyOrderedProductsFetcher> {
        every { getPreviouslyOrderedProductTokens(retailerToken, any()) } returns setOf()
    }
    private val resolver = StoresLikeYoursSeeMoreDataResolver(
        moduleData,
        utils,
        gridBuilder,
        stringTranslator,
        StoresLikeYoursProductSelector(previouslyOrderedProductsFetcher),
    )

    @Test
    fun `finds the retailer in a treatment arm`() {
        assertThat(resolver.treatedRetailer(context)).isEqualTo(sessionData)
    }

    @Test
    fun `finds no retailer outside a treatment arm`() {
        every { moduleData.isInTreatment(sessionData) } returns false

        assertThat(resolver.treatedRetailer(context)).isNull()
    }

    @Test
    fun `offers three times the page limit as candidates`() {
        assertThat(resolver.candidateLimit(context)).isEqualTo(15)
    }

    @Test
    fun `is not found below the see-more minimum`() {
        assertThat(resolver.resolve("Recommender", COMPONENT_NAME, products(2), retailerToken, context)).isNull()
    }

    @Test
    fun `leaves out the products the retailer already ordered`() {
        val products = products(5)
        every {
            previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any())
        } returns setOf(products[1])

        assertThat(resolver.resolve("Recommender", COMPONENT_NAME, products, retailerToken, context)?.recoveryKeys)
            .isEqualTo((products - products[1]).map { ProductForEnrichment(token = it) })
    }

    @Test
    fun `is not found when too few products remain once the ordered ones are left out`() {
        val products = products(4)
        every {
            previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any())
        } returns setOf(products[0], products[1])

        assertThat(resolver.resolve("Recommender", COMPONENT_NAME, products, retailerToken, context)).isNull()
    }

    @Test
    fun `keeps no more candidates than the page limit leaves room for`() {
        val products = products(20)

        assertThat(resolver.resolve("Recommender", COMPONENT_NAME, products, retailerToken, context)).isEqualTo(
            SeeMoreSduiData(
                recommenderClassName = "Recommender",
                onClickEventName = COMPONENT_NAME,
                recoveryKeys = products.take(15).map { ProductForEnrichment(token = it) },
            ),
        )
    }

    @Test
    fun `builds the grid with the translated title`() {
        val data = SeeMoreSduiData(
            recommenderClassName = "Recommender",
            onClickEventName = COMPONENT_NAME,
            recoveryKeys = products(3).map { ProductForEnrichment(token = it) },
        )
        val batch = mockk<TileBatch>()
        val components = listOf(Component())
        var webTitle: String? = null
        every { stringTranslator.get(TITLE_KEY) } returns "Translated title"
        every { gridBuilder.build(context, data, batch, any()) } answers {
            webTitle = arg<() -> String>(3)()
            components
        }

        assertThat(resolver.build(context, data, batch, TITLE_KEY)).isEqualTo(components)
        assertThat(webTitle).isEqualTo("Translated title")
    }

    private fun products(count: Int): List<Token<PRODUCT>> = List(count) { Token.generate() }
}
