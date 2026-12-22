package com.faire.core.jobqueue

import com.faire.core.inject.ActionScopedOptional
import com.faire.metrics.MetricsClient
import com.faire.persistence.ReadSession
import com.faire.persistence.TransactorHook
import com.faire.persistence.WriteSession
import com.faire.settings.JobSettings
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class JobNotReadyException(message: String) : Exception(message)

private const val METRIC_REPLICA_HOOK_CHECK = "job.replica_hook_check"

/**
 * Validates that any replica transaction initiated in a job handler is running against an up-to-date replica.
 * This is needed because the initial job ticket check may have been done on a different replica.
 */
@Singleton
internal class JobTicketCheckReplicaTransactorHook @Inject constructor(
    private val settingsProvider: Provider<Settings>,
    private val jobTicketMasterProvider: Provider<JobTicketMaster>,
    private val jobTicketProvider: ActionScopedOptional<JobTicket>,
    private val metricsClient: MetricsClient,
) : TransactorHook {
    override fun onWriteTransactionBegin(session: WriteSession): Unit = Unit

    override fun onReadTransactionBegin(session: ReadSession) {
        if (!session.replica() || !settingsProvider.get().get(JobSettings.CHECK_JOB_REPLICA_TICKETS)) {
            return
        }

        val ticket = jobTicketProvider.getIfInScope() ?: return

        if (!jobTicketMasterProvider.get().jobReadyToRun(ticket)) {
            metricsClient.addFailure(METRIC_REPLICA_HOOK_CHECK)
            throw JobNotReadyException("Job connected to stale replica without ticket $ticket")
        }

        metricsClient.addSuccess(METRIC_REPLICA_HOOK_CHECK)
    }
}
