package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class PublishableEntitiesFilterTest {
    private val testEntity = DbTestPublishableEntity()

    private fun trueFilter(): PrePublishEventFilter = PrePublishEventFilter { true }
    private fun falseFilter(): PrePublishEventFilter = PrePublishEventFilter { false }

    @Test
    fun `when no filters are provided, returns true`() {
        val filter = PublishableEntitiesPrePublishEventFilterHelper { setOf() }

        assertThat(filter.allowPublish(testEntity)).isTrue()
    }

    @Test
    fun `allowPublish returns false if any filter returns false`() {
        val falseFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf(trueFilter(), falseFilter()) }
        assertThat(falseFilter.allowPublish(testEntity)).isFalse()
    }

    @Test
    fun `allowPublish returns true if all filters return true`() {
        val trueFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf(trueFilter(), trueFilter(), trueFilter()) }
        assertThat(trueFilter.allowPublish(testEntity)).isTrue()
    }
}
