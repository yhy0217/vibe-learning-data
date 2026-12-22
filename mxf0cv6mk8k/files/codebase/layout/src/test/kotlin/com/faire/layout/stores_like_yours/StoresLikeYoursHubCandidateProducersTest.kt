package com.faire.layout.stores_like_yours

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.localization.LocaleKey
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val LIMIT = StoresLikeYoursHubProductCarouselBuilder.MAX_CANDIDATE_PRODUCTS

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursHubCandidateProducersTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val sessionData = FakeRetailerSessionData(retailerToken = retailerToken)
    private val context = StoresLikeYoursHubTestContext(sessionData)
    private val retailer = LayoutRetailer(token = retailerToken.id, countryCode = "USA")
    private val products = List(3) { Token.generate<PRODUCT>() }

    private val moduleData = mockk<StoresLikeYoursModuleData> {
        every { isInTreatment(sessionData) } returns true
    }
    private val topReorderedFetcher = mockk<DynamoTopReorderedProductsFetcher> {
        every { topReorderedProducts(retailerToken, LIMIT) } returns
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products))
    }
    private val popularNearYouFetcher = mockk<DynamoPopularNearYouFetcher> {
        every { popularNearYou(retailer, LIMIT) } returns
            StoresLikeYoursModuleResult.Available(StoresLikeYoursStoreTypeProducts("gift_shop", products))
    }
    private val matchedProductsFetcher = mockk<StoresLikeYoursProductsFetcher> {
        every { products(retailerToken, LIMIT) } returns products.asModuleResult()
    }
    private val signalsFetcher = mockk<StoresLikeYoursSignalsFetcher> {
        every { signals(retailerToken) } returns
            StoresLikeYoursModuleResult.Available(StoresLikeYoursSignals(storeType = "toy stores", chips = listOf()))
    }
    private val storeTypeLabelResolver = mockk<StoresLikeYoursStoreTypeLabelResolver> {
        every { resolve("gift_shop", LocaleKey.ENGLISH) } returns "gift shops"
    }
    private val topReorderedProducer =
        StoresLikeYoursHubTopReorderedCandidatesProducer(moduleData, topReorderedFetcher, storeTypeLabelResolver)
    private val popularNearYouProducer =
        StoresLikeYoursHubPopularNearYouCandidatesProducer(moduleData, popularNearYouFetcher, storeTypeLabelResolver)
    private val matchesProducer =
        StoresLikeYoursHubMatchesCandidatesProducer(moduleData, matchedProductsFetcher, signalsFetcher)

    @Test
    fun `reads each carousel's candidates with its store type`() {
        assertThat(topReorderedProducer.produces(context)?.candidates)
            .isEqualTo(StoresLikeYoursHubProductList(products, "gift shops"))
        assertThat(popularNearYouProducer.produces(context, retailer)?.candidates)
            .isEqualTo(StoresLikeYoursHubProductList(products, "gift shops"))
        assertThat(matchesProducer.produces(context)?.candidates)
            .isEqualTo(StoresLikeYoursHubProductList(products, "toy stores"))
    }

    @Test
    fun `reads nothing when the retailer is not in treatment`() {
        every { moduleData.isInTreatment(sessionData) } returns false

        assertThat(topReorderedProducer.produces(context)).isNull()
        assertThat(popularNearYouProducer.produces(context, retailer)).isNull()
        assertThat(matchesProducer.produces(context)).isNull()
        verify(exactly = 0) { topReorderedFetcher.topReorderedProducts(any(), any()) }
        verify(exactly = 0) { popularNearYouFetcher.popularNearYou(any(), any()) }
        verify(exactly = 0) { matchedProductsFetcher.products(any(), any()) }
    }

    @Test
    fun `produces no candidates for a source that is hidden`() {
        every { topReorderedFetcher.topReorderedProducts(retailerToken, LIMIT) } returns
            StoresLikeYoursModuleResult.Hidden
        every { popularNearYouFetcher.popularNearYou(retailer, LIMIT) } returns StoresLikeYoursModuleResult.Hidden
        every { matchedProductsFetcher.products(retailerToken, LIMIT) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(topReorderedProducer.produces(context)).isNull()
        assertThat(popularNearYouProducer.produces(context, retailer)).isNull()
        assertThat(matchesProducer.produces(context)).isNull()
    }

    @Test
    fun `produces no popular near you candidates without a layout retailer`() {
        assertThat(popularNearYouProducer.produces(context, retailer = null)).isNull()
        verify(exactly = 0) { popularNearYouFetcher.popularNearYou(any(), any()) }
    }

    @Test
    fun `produces the candidates without a store type name when it has no display name`() {
        every { storeTypeLabelResolver.resolve("gift_shop", LocaleKey.ENGLISH) } returns null
        every { signalsFetcher.signals(retailerToken) } returns StoresLikeYoursModuleResult.Hidden

        assertThat(topReorderedProducer.produces(context)?.candidates?.storeType).isNull()
        assertThat(popularNearYouProducer.produces(context, retailer)?.candidates?.storeType).isNull()
        assertThat(matchesProducer.produces(context)?.candidates)
            .isEqualTo(StoresLikeYoursHubProductList(products, storeType = null))
    }

    @Test
    fun `a source failing produces no candidates and leaves the others alone`() {
        every { topReorderedFetcher.topReorderedProducts(retailerToken, LIMIT) } throws
            IllegalStateException("dynamo is down")
        every { matchedProductsFetcher.products(retailerToken, LIMIT) } throws IllegalStateException("search is down")

        assertThat(topReorderedProducer.produces(context)).isNull()
        assertThat(matchesProducer.produces(context)).isNull()
        assertThat(popularNearYouProducer.produces(context, retailer)).isNotNull()
    }
}
