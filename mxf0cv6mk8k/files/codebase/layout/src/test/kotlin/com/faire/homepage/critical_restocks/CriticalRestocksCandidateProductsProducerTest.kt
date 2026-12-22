package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Eligible
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.NotRequested
import com.faire.homepage.critical_restocks.CriticalRestocksEligibleCandidates.Suppressed
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Hit
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.Miss
import com.faire.homepage.critical_restocks.CriticalRestocksHomepageCacheLookup.NotUsed
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_GATE
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.BELOW_MIN_BRANDS
import com.faire.homepage.critical_restocks.CriticalRestocksSelection.SuppressReason.POS_LINKED
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.REQUEST
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.homepage.critical_restocks.metrics.CriticalRestocksStage
import com.faire.layout.LayoutCriticalRestocksSettings.HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.LayoutProduct
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksCandidateProductsProducerTest {
    private val settings = mockk<Settings> {
        every { get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) } returns true
    }
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider> {
        every { getLayoutProducts(any()) } answers { firstArg<Collection<Token<PRODUCT>>>().map(::layoutProduct) }
    }
    private val producer = CriticalRestocksCandidateProductsProducer(settings, layoutEntitiesProvider)

    @Test
    fun `not requested or suppressed eligibility loads nothing`() {
        val suppressedReasons = listOf(
            Suppressed(REQUEST, POS_LINKED, CriticalRestocksStage.POS_LINK),
            Suppressed(REQUEST, BELOW_GATE, CriticalRestocksStage.PURCHASES),
            Suppressed(REQUEST, BELOW_MIN_BRANDS, CriticalRestocksStage.ORDERABILITY),
        )

        assertThat(producer.produces(NotRequested, Result.success(Miss()))).isNull()
        for (suppressed in suppressedReasons) {
            assertThat(producer.produces(suppressed, Result.success(Miss()))).isNull()
        }
        verify(exactly = 0) { layoutEntitiesProvider.getLayoutProducts(any()) }
    }

    @Test
    fun `dlv2 off or homepage cache hit loads nothing`() {
        val eligible = eligible(CriticalRestocksTestData.products(7))
        val cachedScores = eligible.candidates.associate { it.productToken to 0.9 }

        assertThat(producer.produces(eligible, Result.success(NotUsed))).isNull()
        assertThat(producer.produces(eligible, Result.success(Hit(cachedScores)))).isNull()
        verify(exactly = 0) { layoutEntitiesProvider.getLayoutProducts(any()) }
    }

    @Test
    fun `cache miss loads only the eligible candidates in due order`() {
        val products = CriticalRestocksTestData.products(12)

        val candidates = producer.produces(eligible(products), Result.success(Miss()))

        assertThat(candidates?.products?.map { it.token }).isEqualTo(products.map { it.id })
    }

    @Test
    fun `failed cache lookup falls through and loads eligible candidates when dlv2 ranking is on`() {
        val products = CriticalRestocksTestData.products(7)

        val candidates = producer.produces(eligible(products), Result.failure(IllegalStateException("redis")))

        assertThat(candidates?.products?.map { it.token }).isEqualTo(products.map { it.id })
    }

    @Test
    fun `failed cache lookup loads nothing when dlv2 ranking is off`() {
        every { settings.get(REQUEST.retailerSessionData, HOMEPAGE_CRITICAL_RESTOCKS_DLV2_RANKING_261201) } returns false
        val products = CriticalRestocksTestData.products(7)

        val candidates = producer.produces(eligible(products), Result.failure(IllegalStateException("redis")))

        assertThat(candidates).isNull()
        verify(exactly = 0) { layoutEntitiesProvider.getLayoutProducts(any()) }
    }

    @Test
    fun `at most the retrieval bound of candidates with the highest due_final are loaded, even when uncapped`() {
        val bound = CriticalRestocksEarlyRetriever.lookupBound(THRESHOLDS)
        val products = CriticalRestocksTestData.products(bound + 50)
        val uncapped = REQUEST.copy(uncapped = true)

        val candidates = producer.produces(eligible(products, uncapped), Result.success(Miss()))

        assertThat(candidates?.products?.map { it.token }).isEqualTo(products.take(bound).map { it.id })
    }

    private fun eligible(
        products: List<Token<PRODUCT>>,
        request: CriticalRestocksRequest = REQUEST,
    ): Eligible = Eligible(
        request = request,
        thresholds = THRESHOLDS,
        dueScoresComputedAt = NOW,
        candidates = products
            .mapIndexed { index, token ->
                CriticalRestocksCandidate(
                    productToken = token,
                    brandToken = Token.generate<BRAND>(),
                    dueFinal = 1.0 - index * 0.001,
                    lastOrderedAt = NOW.minusDays(10),
                )
            }
            .shuffled(),
    )

    private fun layoutProduct(token: Token<PRODUCT>): LayoutProduct =
        LayoutProduct(token = token.id, name = "name", createdAt = NOW.millis)
}
