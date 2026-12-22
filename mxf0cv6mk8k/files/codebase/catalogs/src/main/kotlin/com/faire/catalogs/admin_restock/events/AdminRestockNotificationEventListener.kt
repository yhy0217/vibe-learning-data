package com.faire.catalogs.admin_restock.events

import com.faire.catalogs.admin_restock.jobs.AdminRestockNotificationJob
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.restock.queries.AdminRestockNotificationQueries
import com.faire.catalogs.settings.AdminRestockNotificationSettings.ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Publishes an [AdminRestockNotificationJob] for every admin with an active subscription to an option that restocked.
 * Product-level events have no option token and resolve to all of the product's options.
 */
@Singleton
@TagProductArea(ProductArea.UPMARKET_PLUS)
internal class AdminRestockNotificationEventListener @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
) : BatchEventConsumer<BackInStockNotificationEvent> {
    override fun consumeBatch(events: List<BackInStockNotificationEvent>) {
        if (events.isEmpty() || !settings.get(ENABLE_ADMIN_RESTOCK_NOTIFICATIONS_261202)) return

        val jobs = transactor.callReplicaReadOnly { session ->
            AdminRestockNotificationQueries.findActiveByProductOptionTokens(session, resolveOptionTokens(session, events))
                .map { AdminRestockNotificationJob(adminUserToken = it.adminUserToken, productOptionToken = it.productOptionToken) }
        }.distinct()

        if (jobs.isEmpty()) return
        jobPublisher.publishInBatch(jobs)
    }

    private fun resolveOptionTokens(
        session: ReadSession,
        events: List<BackInStockNotificationEvent>,
    ): Set<Token<PRODUCT_OPTION>> {
        val optionTokens = events.mapNotNullToSet { it.productOptionToken }
        val productTokens = events.filter { it.productOptionToken == null }.mapToSet { it.productToken }
        return optionTokens + ProductOptionQueries.findOptionTokensForProducts(session, productTokens).values.flatten()
    }
}
