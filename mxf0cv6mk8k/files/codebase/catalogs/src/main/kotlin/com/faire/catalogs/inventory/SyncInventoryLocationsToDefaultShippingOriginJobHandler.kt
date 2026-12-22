package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.inventory.jobs.SyncInventoryLocationsToDefaultShippingOriginJob
import com.faire.catalogs.inventory.persistence.queries.CatalogsBrandShippingOriginQueries
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.service.FaireManagedInventoryLocationCreator
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import com.faire.shipments.ShippingOriginManagedBy
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class SyncInventoryLocationsToDefaultShippingOriginJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val brandReferenceFetcher: BrandReferenceFetcher,
    private val inventoryLocationService: InventoryLocationService,
    private val faireManagedInventoryLocationCreator: FaireManagedInventoryLocationCreator,
    private val settings: Settings,
) : JobHandler<SyncInventoryLocationsToDefaultShippingOriginJob> {
    override fun handle(job: SyncInventoryLocationsToDefaultShippingOriginJob): JobRun {
        return transactor.callPrimary { session ->
            if (!brandReferenceFetcher.existsWithToken(session, job.brandToken)) {
                JobRun.retry("Catalogs brand replica does not exist yet: ${job.brandToken.id}")
            } else {
                reconcileBrandManagedLocation(session, job.brandToken)
                if (settings.get(job.brandToken, ENABLE_FBF_MULTI_LOCATION_261026)) {
                    faireManagedInventoryLocationCreator.findOrCreate(session, job.brandToken)
                }
                JobRun.done()
            }
        }
    }

    private fun reconcileBrandManagedLocation(session: WriteSession, brandToken: Token<BRAND>) {
        val dbCurrentDefaultShippingOrigin = CatalogsBrandShippingOriginQueries.findLiveDefault(
            session = session,
            brandToken = brandToken,
            managedBy = ShippingOriginManagedBy.BRAND,
        )
        if (dbCurrentDefaultShippingOrigin == null) {
            return
        }

        val dbBrandLocation = checkNotNull(
            InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.BRAND,
            ),
        ) {
            "Expected a BRAND-managed inventory location for $brandToken"
        }
        inventoryLocationService.remapBrandShippingOrigin(
            session = session,
            brandToken = brandToken,
            fromBrandShippingOriginToken = dbBrandLocation.brandShippingOriginToken,
            toBrandShippingOriginToken = dbCurrentDefaultShippingOrigin.token,
        )
    }
}
