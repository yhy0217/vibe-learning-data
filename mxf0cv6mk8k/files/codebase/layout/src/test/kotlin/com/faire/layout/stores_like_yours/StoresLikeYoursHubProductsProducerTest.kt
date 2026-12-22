package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.layout.badges.LayoutPreviouslyOrderedProductsFetcher
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MIN = StoresLikeYoursHubProductCarouselBuilder.MIN_PRODUCTS

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursHubProductsProducerTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val context = StoresLikeYoursHubTestContext(sessionData)

    private val topReordered = tokens(MIN + 1)
    private val popularNearYou = tokens(MIN + 1)
    private val matched = tokens(MIN + 1)

    private val moduleData = mockk<StoresLikeYoursModuleData> {
        every { isInTreatment(sessionData) } returns true
    }
    private val previouslyOrderedProductsFetcher = mockk<LayoutPreviouslyOrderedProductsFetcher> {
        every { getPreviouslyOrderedProductTokens(retailerToken, any()) } returns setOf()
    }
    private val producer = StoresLikeYoursHubProductsProducer(
        storesLikeYoursModuleData = moduleData,
        productSelector = StoresLikeYoursProductSelector(previouslyOrderedProductsFetcher),
    )

    @Test
    fun `produces each carousel's products with its store type`() {
        assertThat(produce()).isEqualTo(
            StoresLikeYoursHubProducts(
                topReordered = StoresLikeYoursHubProductList(topReordered, storeType = "gift shops"),
                popularNearYou = StoresLikeYoursHubProductList(popularNearYou, storeType = "gift shops"),
                matches = StoresLikeYoursHubProductList(matched, storeType = "toy stores"),
            ),
        )
    }

    @Test
    fun `produces nothing and reads no orders when the retailer is not in treatment`() {
        every { moduleData.isInTreatment(sessionData) } returns false

        assertThat(produce()).isNull()
        verify(exactly = 0) { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(any(), any()) }
    }

    @Test
    fun `produces nothing and reads no orders when no carousel has candidates`() {
        assertThat(producer.produces(context, topReordered = null, popularNearYou = null, matches = null)).isNull()
        verify(exactly = 0) { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(any(), any()) }
    }

    @Test
    fun `leaves out the products the retailer already ordered`() {
        every { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any()) } returns
            setOf(topReordered[0], popularNearYou[1], matched[2])

        val products = produce()!!

        assertThat(products.topReordered?.products).isEqualTo(topReordered.drop(1))
        assertThat(products.popularNearYou?.products).isEqualTo(popularNearYou - popularNearYou[1])
        assertThat(products.matches?.products).isEqualTo(matched - matched[2])
    }

    @Test
    fun `shows a product several carousels offer only in the first of them`() {
        val products = produce(
            popularNearYou = listOf(topReordered[0]) + popularNearYou,
            matches = listOf(popularNearYou[0], topReordered[1]) + matched,
        )!!

        assertThat(products.topReordered?.products).isEqualTo(topReordered)
        assertThat(products.popularNearYou?.products).isEqualTo(popularNearYou)
        assertThat(products.matches?.products).isEqualTo(matched)
    }

    @Test
    fun `hides a carousel whose products were all taken`() {
        val products = produce(matches = topReordered)!!

        assertThat(products.topReordered?.products).isEqualTo(topReordered)
        assertThat(products.matches).isNull()
    }

    @Test
    fun `hides a carousel whose products were all ordered`() {
        every { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any()) } returns
            popularNearYou.toSet()

        val products = produce()!!

        assertThat(products.popularNearYou).isNull()
        assertThat(products.topReordered?.products).isEqualTo(topReordered)
        assertThat(products.matches?.products).isEqualTo(matched)
    }

    @Test
    fun `keeps the products of a carousel that is hidden for having too few from the later carousels`() {
        val fewTopReordered = topReordered.take(MIN - 1)

        val products = produce(topReordered = fewTopReordered, popularNearYou = fewTopReordered + popularNearYou)!!

        assertThat(products.popularNearYou?.products).isEqualTo(fewTopReordered + popularNearYou)
    }

    @Test
    fun `produces the other carousels when a source has no candidates`() {
        val products = producer.produces(
            context = context,
            topReordered = null,
            popularNearYou = StoresLikeYoursHubPopularNearYouCandidates(list(popularNearYou)),
            matches = StoresLikeYoursHubMatchesCandidates(list(matched)),
        )!!

        assertThat(products.topReordered).isNull()
        assertThat(products.popularNearYou?.products).isEqualTo(popularNearYou)
        assertThat(products.matches?.products).isEqualTo(matched)
    }

    @Test
    fun `still produces the carousels without the ordered filter when the orders cannot be read`() {
        every { previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(retailerToken, any()) } throws
            IllegalStateException("replica is down")

        val products = produce(popularNearYou = listOf(topReordered[0]) + popularNearYou)!!

        assertThat(products.topReordered?.products).isEqualTo(topReordered)
        assertThat(products.popularNearYou?.products).isEqualTo(popularNearYou)
        assertThat(products.matches?.products).isEqualTo(matched)
    }

    private fun produce(
        topReordered: List<Token<PRODUCT>> = this.topReordered,
        popularNearYou: List<Token<PRODUCT>> = this.popularNearYou,
        matches: List<Token<PRODUCT>> = this.matched,
    ): StoresLikeYoursHubProducts? {
        return producer.produces(
            context = context,
            topReordered = StoresLikeYoursHubTopReorderedCandidates(list(topReordered, "gift shops")),
            popularNearYou = StoresLikeYoursHubPopularNearYouCandidates(list(popularNearYou, "gift shops")),
            matches = StoresLikeYoursHubMatchesCandidates(list(matches, "toy stores")),
        )
    }

    private fun list(products: List<Token<PRODUCT>>, storeType: String? = null): StoresLikeYoursHubProductList =
        StoresLikeYoursHubProductList(products, storeType)

    private fun tokens(count: Int): List<Token<PRODUCT>> = List(count) { Token.generate<PRODUCT>() }
}
