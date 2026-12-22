package com.faire.misk.tasks

import com.faire.cluster.TestClusterModule
import com.faire.core.env.ContainerType
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.ListTasksRequest
import com.faire.misk.core.RunTaskRequest
import com.faire.tasks.LeaderHeartbeatTask
import com.faire.tasks.Task
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskRunnerModule
import com.faire.tasks.TasksModule
import com.faire.tasks.persistence.NoopTaskPersistenceModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TASKS)
internal class TasksActionTest {
    private val containerType = ContainerType.DEVELOPMENT

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(TasksModule(containerType))
            install(TestClusterModule)
            install(TaskRunnerModule)
            install(NoopTaskPersistenceModule())
            install(
                TaskConfiguration.builder<TestTask>().manual()
                    .buildModule(),
            )
        }
    }

    @Inject
    private lateinit var tasksAction: TasksAction

    @Inject
    private lateinit var task: TestTask

    @Test
    fun `bound tasks can be listed by simple name`() {
        val response = tasksAction.ListTasks(ListTasksRequest())
        assertThat(response.simpleTaskNames).containsExactly(
            LeaderHeartbeatTask::class.simpleName,
            TestTask::class.simpleName,
        )
    }

    @Test
    fun `tasks can be run by simple name`() {
        val loggingContext = mapOf(
            LoggingMdc.ROOT_OPERATION_ID_KEY to "id",
            LoggingMdc.ROOT_OPERATION_TYPE_KEY to "web",
        )

        assertThat(task.hasRun).isFalse()
        LoggingMdc.withLoggingContext(loggingContext) {
            tasksAction.RunTask(RunTaskRequest("TestTask"))
        }
        assertThat(task.hasRun).isTrue()
    }

    @Singleton
    class TestTask @Inject constructor() : Task {
        var hasRun = false

        override fun doWork() {
            hasRun = true
        }
    }
}
