package com.faire.layout.retailer_assistant

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Int64Range
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantInt64RangesTest {
    @Test
    fun `builds no range without bounds`() {
        assertThat(RetailerAssistantInt64Ranges.fromBounds(lowerBound = null, upperBound = null)).isNull()
    }

    @Test
    fun `keeps both bounds when both are set`() {
        assertThat(RetailerAssistantInt64Ranges.fromBounds(lowerBound = 3, upperBound = 7))
            .isEqualTo(Int64Range(lowerBound = 3, upperBound = 7))
    }

    @Test
    fun `sorts bounds stored backwards`() {
        assertThat(RetailerAssistantInt64Ranges.fromBounds(lowerBound = 9, upperBound = 4))
            .isEqualTo(Int64Range(lowerBound = 4, upperBound = 9))
    }

    @Test
    fun `fills a missing bound from the other one`() {
        assertThat(RetailerAssistantInt64Ranges.fromBounds(lowerBound = 3, upperBound = null))
            .isEqualTo(Int64Range(lowerBound = 3, upperBound = 3))
        assertThat(RetailerAssistantInt64Ranges.fromBounds(lowerBound = null, upperBound = 7))
            .isEqualTo(Int64Range(lowerBound = 7, upperBound = 7))
    }

    @Test
    fun `builds a single-value range only from a set value`() {
        assertThat(RetailerAssistantInt64Ranges.single(5)).isEqualTo(Int64Range(lowerBound = 5, upperBound = 5))
        assertThat(RetailerAssistantInt64Ranges.single(null)).isNull()
    }
}
