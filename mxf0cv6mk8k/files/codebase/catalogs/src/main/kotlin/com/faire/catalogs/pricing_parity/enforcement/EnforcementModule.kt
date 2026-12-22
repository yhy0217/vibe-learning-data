package com.faire.catalogs.pricing_parity.enforcement

import com.faire.catalogs.pricing_parity.enforcement.endpoint.SendMsrpEnforcementTestEmailsAction
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpAppealDecisionEmailJob
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementAppealDecisionEligibilityTask
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementOutreachEligibilityTask
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementProductsDownrankedEligibilityTask
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementRecurringReminderEligibilityTask
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementReminderFirstEligibilityTask
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import misk.web.WebActionModule
import org.joda.time.DateTimeZone

internal object EnforcementModule : KAbstractModule() {
    override fun configure() {
        install(
            TaskConfiguration
                .builder<MsrpEnforcementOutreachEligibilityTask>()
                // Runs 30 minutes after each MsrpReviewOutputTask run (hours 16-18 UTC) so outreach
                // emails go out right after audited price violations are made available to the
                // brand. Runs every day, unlike MsrpReviewOutputTask which only runs on Tuesdays.
                .withCronSchedule("30 16-18 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )
        install(
            TaskConfiguration
                .builder<MsrpEnforcementReminderFirstEligibilityTask>()
                // Runs 15 minutes after MsrpEnforcementOutreachEligibilityTask.
                .withCronSchedule("45 16-18 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )
        install(
            TaskConfiguration
                .builder<MsrpEnforcementProductsDownrankedEligibilityTask>()
                // Runs 30 minutes after MsrpEnforcementOutreachEligibilityTask; the hour range rolls
                // forward by one since the 30-minute offset from :30 crosses into the next hour.
                .withCronSchedule("0 17-19 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )
        install(
            TaskConfiguration
                .builder<MsrpEnforcementAppealDecisionEligibilityTask>()
                // Runs 45 minutes after MsrpEnforcementOutreachEligibilityTask; the hour range rolls
                // forward by one since the 45-minute offset from :30 crosses into the next hour.
                .withCronSchedule("15 17-19 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )
        install(
            TaskConfiguration
                .builder<MsrpEnforcementRecurringReminderEligibilityTask>()
                // Runs an hour after MsrpEnforcementOutreachEligibilityTask, after the one-shot reminder/downranked
                // tasks. Re-notifies brands whose products remain downranked; throttled per brand by the recurring
                // reminder freshness window (default 30 days), and dark until MSRP_RECURRING_REMINDER_ENABLED is on.
                .withCronSchedule("30 17-19 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<SendMsrpEnforcementEmailJob>()
                .queueName("send-msrp-enforcement-email")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<SendMsrpEnforcementEmailJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<SendMsrpAppealDecisionEmailJob>()
                .queueName("send-msrp-appeal-decision-email")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<SendMsrpAppealDecisionEmailJobHandler>()
                .buildModule(),
        )

        install(WebActionModule.create<SendMsrpEnforcementTestEmailsAction>())
    }
}
