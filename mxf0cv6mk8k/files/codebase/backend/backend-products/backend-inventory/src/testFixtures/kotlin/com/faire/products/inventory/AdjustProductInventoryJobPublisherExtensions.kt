// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.jobqueue.TestJobPublisher
import com.faire.products.inventory.committed_inventory.AdjustProductInventoryJob

fun TestJobPublisher.processAdjustProductInventoryJobs() {
    processJobsOfType<AdjustProductInventoryJob>()
}
