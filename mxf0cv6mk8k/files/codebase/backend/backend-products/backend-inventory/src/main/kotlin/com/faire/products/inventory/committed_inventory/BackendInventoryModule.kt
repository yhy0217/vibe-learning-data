// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.backfila.client.BackfillModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.CoreProductInventoryIdempotenceModule

internal object BackendInventoryModule : KAbstractModule() {
    override fun configure() {
        install(BackfillModule.create<SyncCommittedInventoryForBrandBackfill>())
        install(S3DatasourceBackfillModule.create<SyncCommittedInventoryForProductOptionS3Backfill>())

        install(CoreProductInventoryIdempotenceModule)
        install(ProductInventoryAdjusterModule)

        install(AdjustProductInventoryJobModule)
    }
}
