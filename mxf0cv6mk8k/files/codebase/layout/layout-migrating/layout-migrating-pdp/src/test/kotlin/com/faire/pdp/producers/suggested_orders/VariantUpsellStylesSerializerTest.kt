package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VariantUpsellStylesSerializerTest {
    private val gson = Gson()

    private val blackSmall = Token.generate<PRODUCT_OPTION>()
    private val blackMedium = Token.generate<PRODUCT_OPTION>()
    private val navyPack = Token.generate<PREPACK>()

    @Test
    fun `reads each style's options in the order the DAG ranked them`() {
        val json = """
            [
              {
                "score": 13,
                "options": [{"token": "${blackSmall.id}", "score": 12}, {"token": "${blackMedium.id}", "score": 9}]
              },
              {"score": 7, "options": [{"token": "${navyPack.id}", "score": 6}]}
            ]
        """.trimIndent()

        val styles = VariantUpsellStylesSerializer.fromJson(gson, json)

        assertThat(styles).containsExactly(
            RankedStyle(
                score = 13L,
                options = listOf(
                    RankedOption(token = blackSmall, score = 12L),
                    RankedOption(token = blackMedium, score = 9L),
                ),
            ),
            RankedStyle(score = 7L, options = listOf(RankedOption(token = navyPack, score = 6L))),
        )
    }

    @Test
    fun `drops options missing a token or score or with an unknown token, and styles left with no options`() {
        val json = """
            [
              {
                "score": 5,
                "options": [{"token": "${blackSmall.id}", "score": 5}, {"score": 3}, {"token": "${blackMedium.id}"}]
              },
              {"score": 2, "options": [{"token": "", "score": 2}, {"token": "p_notanoption", "score": 2}]},
              {"options": [{"token": "${navyPack.id}", "score": 1}]}
            ]
        """.trimIndent()

        val styles = VariantUpsellStylesSerializer.fromJson(gson, json)

        assertThat(styles).containsExactly(
            RankedStyle(score = 5L, options = listOf(RankedOption(token = blackSmall, score = 5L))),
        )
    }
}
