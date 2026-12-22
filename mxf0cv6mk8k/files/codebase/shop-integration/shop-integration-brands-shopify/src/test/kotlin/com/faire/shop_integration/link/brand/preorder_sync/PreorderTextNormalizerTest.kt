package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderTextNormalizerTest {
    @Test
    fun `strips accents and lowercases`() {
        assertThat(PreorderTextNormalizer.words("Précommande ÉTÉ")).containsExactly("precommande", "ete")
    }

    @Test
    fun `gives the same words for composed and decomposed accents`() {
        assertThat(PreorderTextNormalizer.words("Pre\u0301commande"))
            .isEqualTo(PreorderTextNormalizer.words("Pr\u00e9commande"))
            .containsExactly("precommande")
    }

    @Test
    fun `splits on punctuation, symbols and emoji`() {
        assertThat(PreorderTextNormalizer.words("Pre-Order: ships 03/01! \uD83D\uDE80 Linen & Co."))
            .containsExactly("pre", "order", "ships", "03", "01", "linen", "co")
    }

    @Test
    fun `keeps digits as words`() {
        assertThat(PreorderTextNormalizer.words("Ships March 2027")).containsExactly("ships", "march", "2027")
    }

    @Test
    fun `joins words without separators when compacting`() {
        assertThat(PreorderTextNormalizer.compact("Pre-Order now")).isEqualTo("preordernow")
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "!!! - ..."])
    fun `gives no words for text with no letters or digits`(text: String) {
        with(PreorderTextNormalizer) {
            assertThat(words(text)).isEmpty()
            assertThat(compact(text)).isEmpty()
        }
    }
}
