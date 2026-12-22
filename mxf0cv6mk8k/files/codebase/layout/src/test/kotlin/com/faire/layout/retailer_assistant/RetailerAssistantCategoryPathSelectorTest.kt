package com.faire.layout.retailer_assistant

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantCategoryPathSelectorTest {
    @Test
    fun `selects the deepest path`() {
        val result = RetailerAssistantCategoryPathSelector.select(
            listOf("home", "home|kitchen|mugs", "home|kitchen"),
        )

        assertThat(result).isEqualTo("home|kitchen|mugs")
    }

    @Test
    fun `breaks depth ties lexicographically`() {
        val result = RetailerAssistantCategoryPathSelector.select(
            listOf("home|mugs", "gifts|mugs"),
        )

        assertThat(result).isEqualTo("gifts|mugs")
    }

    @Test
    fun `returns null when every path is blank`() {
        assertThat(RetailerAssistantCategoryPathSelector.select(listOf("", " "))).isNull()
    }

    @Test
    fun `returns null when there is no path`() {
        assertThat(RetailerAssistantCategoryPathSelector.select(listOf())).isNull()
    }
}
