package com.faire.misk.tasks

import com.faire.api.ApiException.Companion.notFound
import com.faire.api.requireRequestNotNull
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.misk.core.ListTasksRequest
import com.faire.misk.core.ListTasksResponse
import com.faire.misk.core.RunTaskRequest
import com.faire.misk.core.RunTaskResponse
import com.faire.misk.core.TasksServiceListTasksBlockingServer
import com.faire.misk.core.TasksServiceRunTaskBlockingServer
import com.faire.tasks.ManualTaskRunner
import com.faire.tasks.TaskDefinitions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

// Currently the monolith will act as the central place to call tasks from, though this can change in the future
// We ensure valid permissions to call these endpoints have been checked in the monolith
// As we roll out sessions propagation we can look to add it to here instead
@Singleton
@TagProductArea(ProductArea.TASKS)
internal class TasksAction @Inject constructor(
    private val tasks: TaskDefinitions,
    private val manualTaskRunner: ManualTaskRunner,
) : WebAction,
    TasksServiceListTasksBlockingServer,
    TasksServiceRunTaskBlockingServer {
    @BackendAccess
    @LogRequest
    override fun ListTasks(request: ListTasksRequest): ListTasksResponse {
        return ListTasksResponse(
            simpleTaskNames = tasks.taskNames,
        )
    }

    @BackendAccess
    @LogRequest
    override fun RunTask(request: RunTaskRequest): RunTaskResponse {
        val taskName = requireRequestNotNull(request.simpleTaskName) { "simpleTaskName" }

        val taskProvider = tasks[taskName] ?: throw notFound(taskName)

        manualTaskRunner.runTask(taskProvider.get())

        return RunTaskResponse()
    }
}
