package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.languages.Language
import com.faire.proto.shop_integration.preorder_sync.PreorderDateKeywordList
import com.faire.settings.FakeSettings
import com.faire.settings.PreorderDateKeywordSetting
import com.faire.settings.PreorderDateKeywordSetting.PREORDER_SYNC_ORDER_DEADLINE_KEYWORDS_BY_LANGUAGE
import com.faire.settings.PreorderDateKeywordSetting.PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE
import com.faire.shop_integration.link.brand.preorder_sync.PreorderKeywords
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderDateKeywordsBuilderTest {
    private val settings = FakeSettings.create(definitions = setOf(PreorderDateKeywordSetting))
    private val builder = PreorderDateKeywordsBuilder(settings)

    @Test
    fun `reads the English default keywords when no values are configured`() {
        val keywords = builder.buildWithDefaultDateAndBrandPreorderKeywords(PreorderKeywords.of(listOf()))

        with(keywords) {
            assertThat(shipDateKeywords.compactKeywords)
                .containsExactlyInAnyOrder("ship", "ships", "shipping", "eta", "preorder")
            assertThat(orderDeadlineKeywords.compactKeywords)
                .containsExactlyInAnyOrder("orderby", "closes", "availableuntil")
        }
    }

    @Test
    fun `flattens every language into one keyword set`() {
        settings.writeSingleValue(
            setting = PREORDER_SYNC_SHIP_DATE_KEYWORDS_BY_LANGUAGE,
            value = mapOf(
                Language.ENG.name to PreorderDateKeywordList(keywords = listOf("ships")),
                Language.FRA.name to PreorderDateKeywordList(keywords = listOf("expédié", "livraison")),
            ),
        )
        settings.writeSingleValue(
            setting = PREORDER_SYNC_ORDER_DEADLINE_KEYWORDS_BY_LANGUAGE,
            value = mapOf(
                Language.ENG.name to PreorderDateKeywordList(keywords = listOf("order by")),
                Language.DEU.name to PreorderDateKeywordList(keywords = listOf("bestellen bis")),
            ),
        )

        val keywords = builder.buildWithDefaultDateAndBrandPreorderKeywords(PreorderKeywords.of(listOf()))

        with(keywords) {
            assertThat(shipDateKeywords.compactKeywords).containsExactlyInAnyOrder("ships", "expedie", "livraison")
            assertThat(orderDeadlineKeywords.compactKeywords).containsExactlyInAnyOrder("orderby", "bestellenbis")
        }
    }

    @Test
    fun `adds the brand's preorder keywords to the ship date keywords only`() {
        val keywords = builder.buildWithDefaultDateAndBrandPreorderKeywords(PreorderKeywords.of(listOf("Coming Soon")))

        with(keywords) {
            assertThat(shipDateKeywords.compactKeywords).contains("comingsoon", "ships")
            assertThat(brandSuppliedPreorderKeywords.compactKeywords).containsExactly("comingsoon")
            assertThat(builtInShipDateKeywords.compactKeywords).doesNotContain("comingsoon")
            assertThat(orderDeadlineKeywords.compactKeywords).doesNotContain("comingsoon")
        }
    }
}
