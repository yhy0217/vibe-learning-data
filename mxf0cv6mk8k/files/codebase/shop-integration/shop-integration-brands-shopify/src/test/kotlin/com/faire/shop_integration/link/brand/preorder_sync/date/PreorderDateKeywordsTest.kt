package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderDateKeywordsTest {
    private val keywords = PreorderDateKeywords(
        builtInShipDateKeywords = PreorderKeywords.of(listOf("ships", "preorder")),
        brandSuppliedPreorderKeywords = PreorderKeywords.of(listOf("drop", "Pre-order")),
        orderDeadlineKeywords = PreorderKeywords.of(listOf("order by")),
    )

    @ParameterizedTest
    @CsvSource(
        textBlock = """
            ships,    BUILT_IN_SHIP_DATE_KEYWORDS
            orderby,  BUILT_IN_ORDER_DEADLINE_KEYWORDS
            drop,     BRAND_SUPPLIED_PREORDER_KEYWORDS
            preorder, BUILT_IN_SHIP_DATE_KEYWORDS""",
    )
    fun `tells built-in keywords from the brand's own, counting a keyword in both as built in`(
        compactKeyword: String,
        origin: PreorderDateKeywordOrigin,
    ) {
        assertThat(keywords.originOf(compactKeyword)).isEqualTo(origin)
    }

    @ParameterizedTest
    @ValueSource(strings = ["ships", "drop", "preorder"])
    fun `reads ship dates after a built-in or a brand-supplied keyword`(compactKeyword: String) {
        assertThat(keywords.shipDateKeywords.compactKeywords).contains(compactKeyword)
    }
}
