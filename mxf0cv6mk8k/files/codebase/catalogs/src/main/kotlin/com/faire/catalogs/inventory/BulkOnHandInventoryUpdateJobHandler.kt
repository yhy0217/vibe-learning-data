package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.jobs.BulkOnHandInventoryUpdateJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class BulkOnHandInventoryUpdateJobHandler @Inject constructor(
    private val productInventoryManager: ProductInventoryManager,
) : JobHandler<BulkOnHandInventoryUpdateJob> {
    override fun handle(job: BulkOnHandInventoryUpdateJob): JobRun {
        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = job.onHandUpdates.associate { it.optionToken to it.onHandQuantity },
            changeSource = job.changeSource,
        )
        return JobRun.done()
    }
}
