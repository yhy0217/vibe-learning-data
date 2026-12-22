package com.faire.shipments.jobs.ups

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.persistence.ShipmentOwnerRouter
import com.faire.vendor.ups.UpsLeadTnShipmentFamilyPersister
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class UpsLeadTnPersistShipmentFamilyJobHandler @Inject constructor(
    private val upsLeadTnShipmentFamilyPersister: UpsLeadTnShipmentFamilyPersister,
    private val shipmentOwnerRouter: ShipmentOwnerRouter,
) : JobHandler<UpsLeadTnPersistShipmentFamilyJob> {
    override fun handle(job: UpsLeadTnPersistShipmentFamilyJob): JobRun {
        val resolved = job.resolved ?: return JobRun.done()
        shipmentOwnerRouter.routeByBrandOwner(resolved.inputShipment.brandOwnerToken)
        upsLeadTnShipmentFamilyPersister.persistShipmentFamily(job)
        return JobRun.done()
    }
}
