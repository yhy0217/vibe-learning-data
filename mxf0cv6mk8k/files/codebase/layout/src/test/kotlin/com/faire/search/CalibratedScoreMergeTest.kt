package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class CalibratedScoreMergeTest {

    @Test
    fun `orders products by calibrated score descending`() {
        val result = merge(
            listOf("a", "b", "c") to mapOf("a" to 0.1, "b" to 0.9, "c" to 0.5),
            listOf("d", "e") to mapOf("d" to 0.3, "e" to 0.7),
        )

        assertThat(result).containsExactly("b", "e", "c", "d", "a")
    }

    @Test
    fun `tie-breaks equal scores by round-robin position`() {
        val result = merge(
            listOf("a1", "a2") to mapOf("a1" to 0.5, "a2" to 0.5),
            listOf("b1", "b2") to mapOf("b1" to 0.5, "b2" to 0.5),
        )

        assertThat(result).containsExactly("a1", "b1", "a2", "b2")
    }

    @Test
    fun `falls back to round-robin when any list is missing scores`() {
        val result = merge(
            listOf("a", "b") to mapOf("a" to 0.4, "b" to 0.9),
            listOf("c", "d") to mapOf(),
        )

        assertThat(result).containsExactly("a", "c", "b", "d")
    }

    @Test
    fun `unscored products within a scored list fall to the end in round-robin order`() {
        val result = merge(
            listOf("a1", "a2", "a3") to mapOf("a2" to 0.8),
            listOf("b1", "b2") to mapOf("b1" to 0.6),
        )

        assertThat(result).containsExactly("a2", "b1", "a1", "b2", "a3")
    }

    @Test
    fun `dedupes by key keeping max score across lists`() {
        val result = merge(
            listOf("a", "b") to mapOf("a" to 0.2, "b" to 0.5),
            listOf("a", "c") to mapOf("a" to 0.9, "c" to 0.4),
        )

        assertThat(result).containsExactly("a", "b", "c")
    }

    @Test
    fun `empty input returns empty result`() {
        assertThat(merge()).isEmpty()
    }

    private fun merge(vararg pairs: Pair<List<String>, Map<String, Double>>): List<String> =
        CalibratedScoreMerge.merge(
            lists = pairs.map { it.first },
            keySelector = { it },
            scoresByList = pairs.map { it.second },
        )
}
