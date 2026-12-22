package com.faire.catalogs.products.inventory

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Adjusts on-hand inventory units for a product option. We do this in a job so that we can easily transition to
 * an RPC call to the service that owns on-hand inventory in the future.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class ResetProductInventoryJobHandler @Inject constructor(
    private val inventoryServiceClient: InventoryServiceClient,
) : JobHandler<ResetProductInventoryJob> {
    override fun handle(job: ResetProductInventoryJob): JobRun {
        inventoryServiceClient.resetInventoryUnits(
            idempotenceToken = job.idempotenceToken,
            productToken = job.productToken,
            quantities = job.quantities,
            changeSource = job.changeSource,
            inventoryLocationToken = job.inventoryLocationToken,
        )

        return JobRun.done()
    }
}
