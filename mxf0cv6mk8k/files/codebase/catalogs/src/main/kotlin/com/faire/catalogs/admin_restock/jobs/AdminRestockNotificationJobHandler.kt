package com.faire.catalogs.admin_restock.jobs

import com.faire.catalogs.admin_restock.service.AdminRestockNotificationDataAssembler
import com.faire.catalogs.admin_restock.service.AdminRestockSlackMessageFormatter
import com.faire.catalogs.persistence.restock.queries.AdminRestockNotificationQueries
import com.faire.catalogs.settings.AdminRestockNotificationSettings.ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.slack.SlackClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Sends the admin one Slack DM for the restocked option, listing every retailer they subscribed on behalf of, and
 * completes those subscriptions. The subscriptions are locked while this runs and the DM is only enqueued if the
 * transaction commits, so a retry or a duplicate job finds them completed and sends nothing. When the option has no
 * units available, which a product-level restock event can mean for some of its options, the subscriptions stay
 * active for the next restock.
 */
@Singleton
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class AdminRestockNotificationJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val slackClient: SlackClient,
    private val dataAssembler: AdminRestockNotificationDataAssembler,
) : JobHandler<AdminRestockNotificationJob> {
    override fun handle(job: AdminRestockNotificationJob): JobRun {
        if (!settings.get(ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202)) return JobRun.done()

        transactor.callPrimary { session ->
            val notifications = AdminRestockNotificationQueries.findActiveForUpdate(
                session = session,
                adminUserToken = job.adminUserToken,
                productOptionToken = job.productOptionToken,
            )
            if (notifications.isEmpty()) return@callPrimary

            val message = dataAssembler.assemble(
                session = session,
                productOptionToken = job.productOptionToken,
                retailerTokens = notifications.map { it.retailerToken },
            ) ?: return@callPrimary
            slackClient.postMessage(
                channel = notifications.maxBy { it.createdAt.millis }.slackUserId,
                message = AdminRestockSlackMessageFormatter.format(message),
                productionOnly = false,
            )
            AdminRestockNotificationQueries.markComplete(session, notifications, clock.currentDateTime())
        }
        return JobRun.done()
    }
}
