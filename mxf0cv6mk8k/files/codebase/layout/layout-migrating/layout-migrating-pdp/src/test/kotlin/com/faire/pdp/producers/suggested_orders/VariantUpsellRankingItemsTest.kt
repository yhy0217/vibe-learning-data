package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedOption
import com.faire.pdp.producers.suggested_orders.VariantUpsellRanking.RankedStyle
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VariantUpsellRankingItemsTest {
    private val gson = Gson()
    private val blackSmall = Token.generate<PRODUCT_OPTION>()

    @Test
    fun `reads the size count, all sizes flag and styles`() {
        val ranking = VariantUpsellRankingItems.fromItem(
            item = item(
                mapOf(
                    "size_count" to 2,
                    "show_all_sizes" to true,
                    "styles" to """[{"score": 5, "options": [{"token": "${blackSmall.id}", "score": 5}]}]""",
                ),
            ),
            gson = gson,
        )

        assertThat(ranking).isEqualTo(
            VariantUpsellRanking(
                sizeCount = 2,
                showAllSizes = true,
                styles = listOf(
                    RankedStyle(score = 5L, options = listOf(RankedOption(token = blackSmall, score = 5L))),
                ),
            ),
        )
    }

    @ParameterizedTest
    @MethodSource("rankings")
    fun `reads back the attributes it writes`(ranking: VariantUpsellRanking) {
        val readBack = VariantUpsellRankingItems.fromItem(
            item = item(VariantUpsellRankingItems.toAttributes(ranking, gson)),
            gson = gson,
        )

        assertThat(readBack).isEqualTo(ranking)
    }

    @ParameterizedTest
    @MethodSource("unrankedItems")
    fun `reads an item it cannot use as unranked`(attributes: Map<String, Any>) {
        val ranking = VariantUpsellRankingItems.fromItem(item = item(attributes), gson = gson)

        assertThat(ranking).isEqualTo(VariantUpsellRanking.UNRANKED)
    }

    private fun item(attributes: Map<String, Any>): DynamoDBItem {
        return DynamoDBItem.generateItem(
            DynamoDBKey(partition = "product_token" to Token.generate<PRODUCT>().id),
            attributes,
        )
    }

    companion object {
        @JvmStatic
        fun rankings(): List<VariantUpsellRanking> {
            return listOf(
                VariantUpsellRanking(
                    sizeCount = 3,
                    showAllSizes = true,
                    styles = listOf(
                        RankedStyle(
                            score = 9L,
                            options = listOf(RankedOption(token = Token.generate<PRODUCT_OPTION>(), score = 8L)),
                        ),
                    ),
                ),
                VariantUpsellRanking(
                    sizeCount = null,
                    showAllSizes = false,
                    styles = listOf(
                        RankedStyle(
                            score = 6L,
                            options = listOf(RankedOption(token = Token.generate<PREPACK>(), score = 6L)),
                        ),
                    ),
                ),
            )
        }

        @JvmStatic
        fun unrankedItems(): List<Map<String, Any>> {
            return listOf(
                mapOf(),
                mapOf("styles" to """[{"score": "high", "options": ["""),
                mapOf("size_count" to "two", "styles" to "[]"),
                mapOf("show_all_sizes" to 1, "styles" to "[]"),
            )
        }
    }
}
