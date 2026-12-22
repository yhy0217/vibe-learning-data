package com.faire.core.event

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class PublisherEnvironmentDispatchFilterTest {
    private val clock = TestClock()
    private val env = FakeEnv()
    private val filter = PublisherEnvironmentDispatchFilter(env)

    @Test
    fun `keeps every event outside of prerelease and staging2`() {
        val productionWrapper = createWrapper(publisherEnvironment = Env.PRODUCTION)
        val otherEnvironmentWrapper = createWrapper(publisherEnvironment = Env.STAGING2)
        val untaggedWrapper = createWrapper(publisherEnvironment = null)

        env.of(Env.PRODUCTION) {
            val dispatchableWrappers = filter.dispatchableInCurrentEnvironment(
                listOf(productionWrapper, otherEnvironmentWrapper, untaggedWrapper),
            )

            assertThat(dispatchableWrappers).containsExactly(productionWrapper, otherEnvironmentWrapper, untaggedWrapper)
        }
    }

    @Test
    fun `keeps matching and untagged events in prerelease`() {
        val matchingWrapper = createWrapper(publisherEnvironment = Env.PRERELEASE)
        val otherEnvironmentWrapper = createWrapper(publisherEnvironment = Env.STAGING2)
        val untaggedWrapper = createWrapper(publisherEnvironment = null)

        env.of(Env.PRERELEASE) {
            val dispatchableWrappers = filter.dispatchableInCurrentEnvironment(
                listOf(matchingWrapper, otherEnvironmentWrapper, untaggedWrapper),
            )

            assertThat(dispatchableWrappers).containsExactly(matchingWrapper, untaggedWrapper)
        }
    }

    @Test
    fun `separates environments that share infrastructure`() {
        val prereleaseWrapper = createWrapper(publisherEnvironment = Env.PRERELEASE)
        val staging2Wrapper = createWrapper(publisherEnvironment = Env.STAGING2)

        env.of(Env.STAGING2, infrastructureName = Env.PRERELEASE) {
            val dispatchableWrappers = filter.dispatchableInCurrentEnvironment(
                listOf(prereleaseWrapper, staging2Wrapper),
            )

            assertThat(dispatchableWrappers).containsExactly(staging2Wrapper)
        }
    }

    private fun createWrapper(publisherEnvironment: String?): EventWrapper<Event> {
        return EventWrapper(
            event = TestEvent(),
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = null,
            root_operation_type = null,
            publisher = "backend",
            publisher_region = "us-east-1",
            publisher_environment = publisherEnvironment,
        )
    }

    private class TestEvent : Event {
        override fun shardingKey(): String = "test"
    }
}
