package com.faire.catalogs.products.service

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.post_transaction_work.PostTransactionWorkHandler
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.products.back_in_stock.ProductBackInStockNotification
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Publishes the [BackInStockNotificationEvent] for one back-in-stock notification. The post-transaction work worker
 * runs it after the recording transaction commits.
 *
 * The worker calls this outside any transaction, where [EventPublisher.publish] sends synchronously: a failed send
 * throws, and the worker retries the record with backoff before dead-lettering it. The publisher always sets the
 * product and brand tokens, so the `requireNotNull` checks only guard against a malformed record.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class ProductBackInStockNotificationWorkHandler @Inject constructor(
    private val eventPublisher: EventPublisher,
) : PostTransactionWorkHandler<ProductBackInStockNotification> {
    override fun handle(payload: ProductBackInStockNotification) {
        eventPublisher.publish(
            BackInStockNotificationEvent(
                productToken = requireNotNull(payload.productToken?.toValidatedToken()) { "productToken" },
                productOptionToken = payload.productOptionToken?.toValidatedToken(),
                brandToken = requireNotNull(payload.brandToken?.toValidatedToken()) { "brandToken" },
            ),
        )
    }
}
