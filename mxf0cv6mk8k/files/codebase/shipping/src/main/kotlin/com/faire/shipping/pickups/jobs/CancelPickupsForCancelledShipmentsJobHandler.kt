package com.faire.shipping.pickups.jobs

import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.MigratingEntityRouter
import com.faire.shipments.backend_views.BrandOrderRoutingKeyResolver
import com.faire.shipments.pickups.ScheduledPickupService
import com.faire.shipping.migrations.infra.ScheduledPickupShippingDbMigrationConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

@OperationalDoc(
    purpose = "Releases the scheduled pickups of shipments that were just cancelled, cancelling them with the carrier " +
        "and notifying the brand. Published by CancelShipmentsRPCAction after the shipment cancellation commits.",
    failureImpact = "The pickup stays scheduled after its shipments are cancelled, so the brand cannot schedule a new " +
        "pickup until it is released and the carrier may still send a driver. Retried up to 3 times.",
)
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class CancelPickupsForCancelledShipmentsJobHandler @Inject constructor(
    private val scheduledPickupService: ScheduledPickupService,
    private val brandOrderRoutingKeyResolver: BrandOrderRoutingKeyResolver,
    private val migratingEntityRouter: MigratingEntityRouter,
) : JobHandler<CancelPickupsForCancelledShipmentsJob> {
    override fun handle(job: CancelPickupsForCancelledShipmentsJob): JobRun {
        val brandToken = brandOrderRoutingKeyResolver.resolveBrandToken(job.brandOrderToken)
        if (brandToken == null) {
            migratingEntityRouter.routeToUnkeyedDatabase(ScheduledPickupShippingDbMigrationConfiguration)
        } else {
            migratingEntityRouter.route(ScheduledPickupShippingDbMigrationConfiguration, brandToken)
        }

        scheduledPickupService.cancelPickupsForCancelledShipments(
            brandOrderToken = job.brandOrderToken,
            shipmentTokens = job.shipmentTokens,
        )
        return JobRun.done()
    }
}
