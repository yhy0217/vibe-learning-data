package com.faire.layout.recommendations.sdui

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class GridFillCalculatorTest {
    @Test
    fun `keeps a partial first row when there are fewer products than columns`() {
        assertThat(
            GridFillCalculator.completeRowCount(availableProductCount = 3, columns = 5, maxRows = 2),
        ).isEqualTo(3)
    }

    @Test
    fun `drops an incomplete second row so a 7-tile set fills one 5-column row`() {
        assertThat(
            GridFillCalculator.completeRowCount(availableProductCount = 7, columns = 5, maxRows = 2),
        ).isEqualTo(5)
    }

    @Test
    fun `caps control at two full 5-column rows`() {
        assertThat(
            GridFillCalculator.completeRowCount(availableProductCount = 12, columns = 5, maxRows = 2),
        ).isEqualTo(10)
    }

    @Test
    fun `caps an 11-tile set at two full 5-column rows`() {
        assertThat(
            GridFillCalculator.completeRowCount(availableProductCount = 11, columns = 5, maxRows = 2),
        ).isEqualTo(10)
    }

    @Test
    fun `keeps a full 6 by 2 grid`() {
        assertThat(
            GridFillCalculator.completeRowCount(availableProductCount = 12, columns = 6, maxRows = 2),
        ).isEqualTo(12)
    }
}
