package com.faire.shop_integration.shopify_sales_channel

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackPostedMetric.ResourceAge
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyProductResourceFeedbackPostedMetricTest {
    @ParameterizedTest
    @CsvSource(
        "0, UNDER_TEN_MINUTES",
        "1, UNDER_TEN_MINUTES",
        "599, UNDER_TEN_MINUTES",
        "600, TEN_MINUTES_TO_ONE_HOUR",
        "3599, TEN_MINUTES_TO_ONE_HOUR",
        "3600, ONE_HOUR_TO_ONE_DAY",
        "86399, ONE_HOUR_TO_ONE_DAY",
        "86400, ONE_DAY_TO_SEVEN_DAYS",
        "604799, ONE_DAY_TO_SEVEN_DAYS",
        "604800, OVER_SEVEN_DAYS",
        "6048000, OVER_SEVEN_DAYS",
    )
    fun `buckets the resource age at each boundary`(ageSeconds: Long, expected: ResourceAge) {
        assertThat(ResourceAge.of(Duration.ofSeconds(ageSeconds))).isEqualTo(expected)
    }

    @Test
    fun `treats a resource updated in the future as the freshest bucket`() {
        assertThat(ResourceAge.of(Duration.ofSeconds(-30L))).isEqualTo(ResourceAge.UNDER_TEN_MINUTES)
    }

    @Test
    fun `exposes the low cardinality label value of every bucket`() {
        assertThat(ResourceAge.entries.map { it.label })
            .containsExactly("lt_10m", "10m_1h", "1h_24h", "1d_7d", "gt_7d")
    }
}
