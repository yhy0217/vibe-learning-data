package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.NOW
import com.faire.homepage.critical_restocks.CriticalRestocksTestData.THRESHOLDS
import com.faire.layout.CriticalRestocksThresholds
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksRankerTest {
    private val brandA = Token.generate<BRAND>()
    private val brandB = Token.generate<BRAND>()
    private val brandC = Token.generate<BRAND>()

    @Test
    fun `candidates are ranked by due_final across brands`() {
        val a = candidate(brandA, dueFinal = 0.10)
        val b = candidate(brandB, dueFinal = 0.30)
        val c = candidate(brandC, dueFinal = 0.20)

        assertThat(rank(listOf(a, b, c))).containsExactly(b, c, a)
    }

    @Test
    fun `due_final ties rank the most recent order first, then the product token`() {
        val older = candidate(brandA, lastOrderedAt = NOW.minusDays(10))
        val newer = candidate(brandB, lastOrderedAt = NOW.minusDays(2))
        val tiedByToken = listOf(candidate(brandC), candidate(brandC)).sortedBy { it.productToken.id }

        assertThat(rank(listOf(older, newer))).containsExactly(newer, older)
        assertThat(rank(tiedByToken.reversed())).isEqualTo(tiedByToken)
    }

    @Test
    fun `a brand has at most two tiles in the first six and the extras follow the window`() {
        val a = List(4) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }
        val b = List(2) { candidate(brandB, dueFinal = 0.30 - it * 0.01) }
        val c = List(3) { candidate(brandC, dueFinal = 0.20 - it * 0.01) }

        val ranked = rank(a + b + c)

        assertThat(ranked.take(6)).containsExactly(a[0], a[1], b[0], b[1], c[0], c[1])
        assertThat(ranked.drop(6)).containsExactly(a[2], a[3], c[2])
    }

    @Test
    fun `the cap only constrains the first window`() {
        val a = List(9) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }
        val b = List(6) { candidate(brandB, dueFinal = 0.20 - it * 0.01) }

        val ranked = rank(a + b)

        assertThat(ranked.take(6)).containsExactly(a[0], a[1], b[0], b[1], a[2], a[3])
        assertThat(ranked.drop(6)).hasSize(9)
    }

    @Test
    fun `with too few brands the deferred tiles still fill the window in rank order`() {
        val a = List(5) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }
        val b = List(1) { candidate(brandB, dueFinal = 0.10) }

        val ranked = rank(a + b)

        assertThat(ranked.take(6)).containsExactly(a[0], a[1], b[0], a[2], a[3], a[4])
    }

    @Test
    fun `a single brand keeps its due order`() {
        val tiles = List(8) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }

        assertThat(rank(tiles.reversed())).isEqualTo(tiles)
    }

    @Test
    fun `fewer candidates than the window and an empty list are handled`() {
        val tiles = List(3) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }

        assertThat(rank(tiles)).isEqualTo(tiles)
        assertThat(rank(listOf())).isEmpty()
    }

    @Test
    fun `the cap and window come from config`() {
        val a = List(4) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }
        val b = List(4) { candidate(brandB, dueFinal = 0.20 - it * 0.01) }

        val ranked = rank(a + b, THRESHOLDS.copy(perBrandCap = 1, firstNWindow = 2))

        assertThat(ranked.take(2)).containsExactly(a[0], b[0])
        assertThat(ranked.drop(2)).containsExactly(a[1], a[2], a[3], b[1], b[2], b[3])
    }

    @Test
    fun `a window of zero only orders by score`() {
        val a = List(3) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }

        assertThat(rank(a.reversed(), THRESHOLDS.copy(firstNWindow = 0))).isEqualTo(a)
    }

    @Test
    fun `dlv2 scores rank across brands ahead of due_final`() {
        val highDue = candidate(brandA, dueFinal = 0.30)
        val highScore = candidate(brandB, dueFinal = 0.05)

        val ranked = rank(
            listOf(highDue, highScore),
            dlv2Scores = mapOf(highDue.productToken to 0.1, highScore.productToken to 0.9),
        )

        assertThat(ranked).containsExactly(highScore, highDue)
    }

    @Test
    fun `candidates without a dlv2 score rank after scored ones in due order`() {
        val scored = candidate(brandA, dueFinal = 0.05)
        val unscoredHigh = candidate(brandB, dueFinal = 0.30)
        val unscoredLow = candidate(brandC, dueFinal = 0.20)

        val ranked = rank(
            listOf(unscoredLow, unscoredHigh, scored),
            dlv2Scores = mapOf(scored.productToken to 0.01),
        )

        assertThat(ranked).containsExactly(scored, unscoredHigh, unscoredLow)
    }

    @Test
    fun `dlv2 score ties fall back to due_final`() {
        val lowerDue = candidate(brandA, dueFinal = 0.10)
        val higherDue = candidate(brandB, dueFinal = 0.20)
        val scores = mapOf(lowerDue.productToken to 0.5, higherDue.productToken to 0.5)

        assertThat(rank(listOf(lowerDue, higherDue), dlv2Scores = scores)).containsExactly(higherDue, lowerDue)
    }

    @Test
    fun `the brand cap applies to the dlv2 order`() {
        val a = List(4) { candidate(brandA) }
        val b = List(4) { candidate(brandB) }
        val c = List(1) { candidate(brandC) }
        val scores = (a + b + c).mapIndexed { index, tile -> tile.productToken to 1.0 - index * 0.1 }.toMap()

        val ranked = rank(a + b + c, dlv2Scores = scores)

        assertThat(ranked.take(6)).containsExactly(a[0], a[1], b[0], b[1], c[0], a[2])
        assertThat(ranked.drop(6)).containsExactly(a[3], b[2], b[3])
    }

    @Test
    fun `applying the brand cap to an already capped order changes nothing`() {
        val a = List(4) { candidate(brandA, dueFinal = 0.50 - it * 0.01) }
        val b = List(4) { candidate(brandB, dueFinal = 0.20 - it * 0.01) }
        val c = List(1) { candidate(brandC, dueFinal = 0.10) }
        val capped = rank(a + b + c)

        val again = CriticalRestocksRanker.limitBrandsInFirstWindow(capped, THRESHOLDS) { it.brandToken }

        assertThat(again).isEqualTo(capped)
    }

    private fun rank(
        candidates: List<CriticalRestocksCandidate>,
        thresholds: CriticalRestocksThresholds = THRESHOLDS,
        dlv2Scores: Map<Token<PRODUCT>, Double> = mapOf(),
    ): List<CriticalRestocksCandidate> = CriticalRestocksRanker.rank(candidates, dlv2Scores, thresholds)

    private fun candidate(
        brandToken: Token<BRAND>,
        dueFinal: Double = 0.2,
        lastOrderedAt: DateTime = NOW.minusDays(10),
    ): CriticalRestocksCandidate = CriticalRestocksCandidate(
        productToken = Token.generate<PRODUCT>(),
        brandToken = brandToken,
        dueFinal = dueFinal,
        lastOrderedAt = lastOrderedAt,
    )
}
