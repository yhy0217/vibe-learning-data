// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.common.toJavaDuration
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.ProductSetting
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class BackendBackInStockListener @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : BatchEventConsumer<BackInStockNotificationEvent> {
    override fun consumeBatch(events: List<BackInStockNotificationEvent>) {
        val debounceDelay = settings.get(ProductSetting.BACKEND_BRAND_EDIT_DEBOUNCE_DELAY).toJavaDuration()
        val jobs = events.map { event ->
            JobWithDelay(
                job = BackInStockJob(
                    productToken = event.productToken,
                    productOptionToken = event.productOptionToken,
                ),
                delay = debounceDelay,
            )
        }
        jobPublisher.publishBatch(jobs)
    }
}
