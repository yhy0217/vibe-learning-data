package com.faire.core.event

import com.faire.core.event.PrePublishEventFilterPriority.Priority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class PublishableEntitiesPrePublishEventFilterHelperTest {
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

    @Test
    fun `allowPublish short-circuits on negative case`() {
        run {
            val first = RecordingFilter()
            val second = RecordingFilter()

            val noShortCircuitFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf(first, second, falseFilter()) }
            assertThat(noShortCircuitFilter.allowPublish(testEntity)).isFalse()
            assertThat(first.allowPublishCalled).isTrue()
            assertThat(second.allowPublishCalled).isTrue()
        }

        run {
            val first = RecordingFilter()
            val third = RecordingFilter()

            val shortCircuitFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf(first, falseFilter(), third) }
            assertThat(shortCircuitFilter.allowPublish(testEntity)).isFalse()
            assertThat(first.allowPublishCalled).isTrue()
            assertThat(third.allowPublishCalled).isFalse()
        }

        run {
            val second = RecordingFilter()
            val third = RecordingFilter()

            val shortCircuitFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf(falseFilter(), second, third) }
            assertThat(shortCircuitFilter.allowPublish(testEntity)).isFalse()
            assertThat(second.allowPublishCalled).isFalse()
            assertThat(third.allowPublishCalled).isFalse()
        }
    }

    @Test
    fun `allowPublish does not short-circuit on positive case`() {
        val second = RecordingFilter()
        val third = RecordingFilter()

        val noShortCircuitFilter = PublishableEntitiesPrePublishEventFilterHelper { setOf(trueFilter(), second, third) }
        assertThat(noShortCircuitFilter.allowPublish(testEntity)).isTrue()
        assertThat(second.allowPublishCalled).isTrue()
        assertThat(third.allowPublishCalled).isTrue()
    }

    private class RecordingFilter : PrePublishEventFilter {
        var allowPublishCalled = false
        override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean {
            allowPublishCalled = true
            return true
        }
    }

    // intentionally unannotated to test defaulting to NORMAL
    private open class PriorityFilter(val capture: () -> Int) : PrePublishEventFilter {
        var capturedValue: Int? = null
        override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean {
            capturedValue = capture()
            return true
        }
    }

    @PrePublishEventFilterPriority(Priority.LOW)
    private class LowPriorityFilter(capture: () -> Int) : PriorityFilter(capture)

    @PrePublishEventFilterPriority(Priority.NORMAL)
    private class NormalPriorityFilter(capture: () -> Int) : PriorityFilter(capture)

    @PrePublishEventFilterPriority(Priority.HIGH)
    private class HighPriorityFilter(capture: () -> Int) : PriorityFilter(capture)

    @Test
    fun `filters are called in priority order`() {
        var callValue = 0
        val captureFunction = {
            val current = callValue
            callValue++
            current
        }

        val lowPriorityFilter = LowPriorityFilter(captureFunction)
        val normalPriorityFilter = NormalPriorityFilter(captureFunction)
        val defaultPriorityFilter = PriorityFilter(captureFunction)
        val highPriorityFilter = HighPriorityFilter(captureFunction)

        val filter = PublishableEntitiesPrePublishEventFilterHelper {
            setOf(
                lowPriorityFilter,
                normalPriorityFilter,
                defaultPriorityFilter,
                highPriorityFilter,
            )
        }
        filter.allowPublish(testEntity)

        // high should come first, then normal and default should be left in insertion order, and low should be last
        assertThat(highPriorityFilter.capturedValue).isEqualTo(0)
        assertThat(normalPriorityFilter.capturedValue).isEqualTo(1)
        assertThat(defaultPriorityFilter.capturedValue).isEqualTo(2)
        assertThat(lowPriorityFilter.capturedValue).isEqualTo(3)
    }
}
