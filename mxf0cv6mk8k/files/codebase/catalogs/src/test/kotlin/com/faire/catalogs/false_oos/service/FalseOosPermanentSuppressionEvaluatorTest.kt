package com.faire.catalogs.false_oos.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class FalseOosPermanentSuppressionEvaluatorTest {
    private val firstExcludedAt: DateTime = DateTime.parse("2026-04-29T21:00:00.000Z")

    @Test
    fun `returns true when firstExcludedAt is more than 1 year ago`() {
        val now = firstExcludedAt.plusDays(366)

        assertThat(FalseOosPermanentSuppressionEvaluator.isPermanentlySuppressed(firstExcludedAt, now)).isTrue()
    }

    @Test
    fun `returns true at exactly the 1 year boundary`() {
        val now = firstExcludedAt.plusYears(1)

        assertThat(FalseOosPermanentSuppressionEvaluator.isPermanentlySuppressed(firstExcludedAt, now)).isTrue()
    }

    @Test
    fun `returns false when firstExcludedAt is less than 1 year ago`() {
        val now = firstExcludedAt.plusDays(364)

        assertThat(FalseOosPermanentSuppressionEvaluator.isPermanentlySuppressed(firstExcludedAt, now)).isFalse()
    }
}
