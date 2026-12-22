// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Adjusts both on hand and committed inventory units as required.
 *
 * @see AdjustProductInventoryJob
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class AdjustProductInventoryJobHandler @Inject constructor(
    private val inventoryServiceClient: InventoryServiceClient,
) : JobHandler<AdjustProductInventoryJob> {
    override fun handle(job: AdjustProductInventoryJob): JobRun {
        inventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = job.idempotenceToken,
            productToken = job.productToken,
            adjustments = job.adjustments,
            changeSource = job.changeSource,
        )
        return JobRun.done()
    }
}
