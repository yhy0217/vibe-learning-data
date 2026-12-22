package com.faire.misk.persistence

import com.faire.core.inject.getInstance
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.tasks.TaskDefinitions
import com.google.inject.Injector
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

@TagProductArea(ProductArea.WEBSERVER)
abstract class DependencyInjectionBaseTest {

    @Test
    fun `no duplicate task bindings`() {
        val injector = createInjector()

        val boundTasks = injector.getInstance<TaskDefinitions>()

        val seenBoundTaskNames = mutableSetOf<String>()
        assertThat(boundTasks.taskNames).allSatisfy { taskName ->
            assertThat(seenBoundTaskNames.add(taskName))
                .withFailMessage("Duplicate task binding for $taskName")
                .isTrue()
        }
    }

    protected abstract fun createInjector(): Injector
}
