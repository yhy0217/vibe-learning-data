package com.faire.catalogs.pricing_parity.mispricing
import com.faire.catalogs.pricing_parity.mispricing.service.EgregiousPricesForReviewSampler
import com.faire.catalogs.pricing_parity.mispricing.service.EgregiousPricesForReviewSampler.PriceCandidate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import kotlin.random.Random

@TagProductArea(ProductArea.PRICING_PARITY)
internal class EgregiousPricesForReviewSamplerTest {

    @Test
    fun `returns empty list when candidates are empty`() {
        assertThat(EgregiousPricesForReviewSampler.sample(listOf(), limit = 5)).isEmpty()
    }

    @Test
    fun `returns empty list when limit is zero`() {
        val candidates = listOf(buildCandidate())
        assertThat(EgregiousPricesForReviewSampler.sample(candidates, limit = 0)).isEmpty()
    }

    @Test
    fun `returns empty list when limit is negative`() {
        val candidates = listOf(buildCandidate())
        assertThat(EgregiousPricesForReviewSampler.sample(candidates, limit = -1)).isEmpty()
    }

    @Test
    fun `returns all candidates when count is below limit`() {
        val productToken = Token.generate<PRODUCT>()
        val candidates = List(3) { buildCandidate(productToken) }

        val result = EgregiousPricesForReviewSampler.sample(candidates, limit = 10, random = Random(42))

        assertThat(result).hasSize(3)
        assertThat(result).containsExactlyInAnyOrderElementsOf(candidates.map { it.priceToken })
    }

    @Test
    fun `respects the limit`() {
        val candidates = List(20) { buildCandidate() }

        val result = EgregiousPricesForReviewSampler.sample(candidates, limit = 5, random = Random(42))

        assertThat(result).hasSize(5)
    }

    @Test
    fun `covers distinct products before repeating any product`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val productC = Token.generate<PRODUCT>()

        val candidatesA = List(3) { buildCandidate(productA) }
        val candidatesB = List(3) { buildCandidate(productB) }
        val candidatesC = List(3) { buildCandidate(productC) }

        val allCandidates = candidatesA + candidatesB + candidatesC
        val priceToProduct = allCandidates.associate { it.priceToken to it.productToken }

        // Limit of 3 means exactly one per product.
        val result = EgregiousPricesForReviewSampler.sample(allCandidates, limit = 3, random = Random(42))

        assertThat(result).hasSize(3)
        val selectedProducts = result.map { priceToProduct[it] }
        assertThat(selectedProducts).containsExactlyInAnyOrder(productA, productB, productC)
    }

    @Test
    fun `cycles back to already-sampled products when limit exceeds distinct product count`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()

        val candidatesA = List(3) { buildCandidate(productA) }
        val candidatesB = List(3) { buildCandidate(productB) }

        val allCandidates = candidatesA + candidatesB
        val priceToProduct = allCandidates.associate { it.priceToken to it.productToken }

        // Limit of 4 means 2 rounds: 1 from each product in round 1, then 1 from each product in round 2.
        val result = EgregiousPricesForReviewSampler.sample(allCandidates, limit = 4, random = Random(42))

        assertThat(result).hasSize(4)
        val selectedProducts = result.map { priceToProduct[it] }
        // Both products appear twice.
        assertThat(selectedProducts.count { it == productA }).isEqualTo(2)
        assertThat(selectedProducts.count { it == productB }).isEqualTo(2)
    }

    @Test
    fun `produces deterministic output for a given seed`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val candidates = List(3) { buildCandidate(productA) } + List(3) { buildCandidate(productB) }

        val resultA = EgregiousPricesForReviewSampler.sample(candidates, limit = 4, random = Random(123))
        val resultB = EgregiousPricesForReviewSampler.sample(candidates, limit = 4, random = Random(123))

        assertThat(resultA).isEqualTo(resultB)
    }

    @Test
    fun `returns only unique price tokens`() {
        val productA = Token.generate<PRODUCT>()
        val candidates = List(5) { buildCandidate(productA) }

        val result = EgregiousPricesForReviewSampler.sample(candidates, limit = 10, random = Random(42))

        assertThat(result).doesNotHaveDuplicates()
    }

    @Test
    fun `URL-heavy single product does not crowd out other products when limit is below product count`() {
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val productC = Token.generate<PRODUCT>()
        val productD = Token.generate<PRODUCT>()

        // Product A has 5 URL-backed options; B, C, D each have 1 non-URL option.
        val candidatesA = List(5) { buildCandidate(productA) }
        val candidatesB = listOf(buildCandidate(productB))
        val candidatesC = listOf(buildCandidate(productC))
        val candidatesD = listOf(buildCandidate(productD))

        val allCandidates = candidatesA + candidatesB + candidatesC + candidatesD
        val priceTokensWithUrl = candidatesA.mapToSet { it.priceToken }

        // With limit=3 and 4 products, we should get 3 distinct products (not 3 from product A).
        val result = EgregiousPricesForReviewSampler.sample(
            candidates = allCandidates,
            limit = 3,
            priceTokensWithUrl = priceTokensWithUrl,
            random = Random(42),
        )

        assertThat(result).hasSize(3)
        val selectedProducts = allCandidates.associate { it.priceToken to it.productToken }
        assertThat(result.mapToSet { selectedProducts[it] }).hasSize(3)
    }

    @Test
    fun `URL-having products are prioritized over non-URL products when limit is below product count`() {
        val productWithUrl = Token.generate<PRODUCT>()
        val productWithoutUrl1 = Token.generate<PRODUCT>()
        val productWithoutUrl2 = Token.generate<PRODUCT>()

        val urlCandidate = buildCandidate(productWithUrl)
        val nonUrlCandidates = listOf(
            buildCandidate(productWithoutUrl1),
            buildCandidate(productWithoutUrl2),
        )
        val allCandidates = listOf(urlCandidate) + nonUrlCandidates

        // Limit of 1: only one product selected; the URL-having one must be chosen.
        val result = EgregiousPricesForReviewSampler.sample(
            candidates = allCandidates,
            limit = 1,
            priceTokensWithUrl = setOf(urlCandidate.priceToken),
            random = Random(42),
        )

        assertThat(result).hasSize(1)
        assertThat(result.first()).isEqualTo(urlCandidate.priceToken)
    }

    private fun buildCandidate(
        productToken: Token<PRODUCT> = Token.generate(),
    ): PriceCandidate = PriceCandidate(
        priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(),
        productToken = productToken,
    )
}
