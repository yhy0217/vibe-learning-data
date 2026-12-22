package com.faire.catalogs.product_option_3d_models.jobs.handlers

import com.faire.catalogs.product_option_3d_models.jobs.handlers.ProductOption3dModelGenerationTimeout.isTimedOut
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOption3dModelGenerationTimeoutTest {
    @Test
    fun `times out at the configured duration`() {
        assertThat(isTimedOut(startedAtMillis = 0L, nowMillis = 299_999L, timeoutMillis = 300_000L)).isFalse()
        assertThat(isTimedOut(startedAtMillis = 0L, nowMillis = 300_000L, timeoutMillis = 300_000L)).isTrue()
    }
}
