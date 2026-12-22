package com.faire.shipments.backend_views

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.yawn.query.YawnCompilationContext
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class TrackingCodeCaseInsensitiveEqualsTest {
    private val context = YawnCompilationContext(withSubQuery = false)

    @Test
    fun `compiles to a lower() equality restriction`() {
        val criterion = TrackingCodeCaseInsensitiveEquals<Any>("AbC123").compile(context)

        assertThat(criterion.toString()).isEqualTo("lower({alias}.tracking_code) = lower(?)")
    }

    @Test
    fun `IN with a single tracking code compiles to a single-element IN clause`() {
        val criterion = TrackingCodeCaseInsensitiveIn<Any>(listOf("AbC123")).compile(context)

        assertThat(criterion.toString()).isEqualTo("lower({alias}.tracking_code) in (lower(?))")
    }

    @Test
    fun `IN with multiple tracking codes compiles to a multi-element IN clause`() {
        val criterion = TrackingCodeCaseInsensitiveIn<Any>(listOf("AbC123", "XyZ789")).compile(context)

        assertThat(criterion.toString()).isEqualTo("lower({alias}.tracking_code) in (lower(?), lower(?))")
    }

    @Test
    fun `IN with an empty collection compiles to an always-false restriction`() {
        val criterion = TrackingCodeCaseInsensitiveIn<Any>(listOf()).compile(context)

        assertThat(criterion.toString()).isEqualTo("1 = 0")
    }
}
