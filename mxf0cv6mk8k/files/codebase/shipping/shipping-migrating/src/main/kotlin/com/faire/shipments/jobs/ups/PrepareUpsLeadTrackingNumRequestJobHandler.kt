package com.faire.shipments.jobs.ups

import com.faire.common.mapNotNullToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.backend_views.MigratingShipmentViewQueries
import com.faire.vendor.easypost.shipment_tracking.validators.StrictUpsTrackingCodeValidator
import com.faire.vendor.ups.DbUpsSftpLeadTnInputShipment
import com.faire.vendor.ups.UpsSftpLeadTnInputShipmentQueries
import com.faire.vendor.ups.api.UpsServiceAccount
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class PrepareUpsLeadTrackingNumRequestJobHandler @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val secretConfigVars: SecretConfigVars,
    private val dbUpsSftpLeadTnInputShipmentFactory: DbUpsSftpLeadTnInputShipment.Factory,
) : JobHandler<PrepareUpsLeadTrackingNumRequestJob> {
    override fun handle(job: PrepareUpsLeadTrackingNumRequestJob): JobRun {
        if (job.shipmentTokens.isEmpty()) return JobRun.done()

        val upsAccountNumbers = getUpsAccountNumbers()
        val now = clock.currentDateTime()

        transactor.callPrimary { session ->
            val shipments = MigratingShipmentViewQueries
                .findByTokens(session, job.shipmentTokens)
                .filter {
                    it.provider == UPS && !it.trackingCode.isSwfTrackingCode(upsAccountNumbers)
                }

            val seenTrackingCodes = UpsSftpLeadTnInputShipmentQueries
                .findPendingByTrackingCodes(session, shipments.mapNotNull { it.trackingCode })
                .mapTo(mutableSetOf()) { it.trackingCode }

            for (shipment in shipments) {
                if (StrictUpsTrackingCodeValidator.isValidTrackingCode(shipment.trackingCode)) {
                    if (!seenTrackingCodes.add(shipment.trackingCode!!)) continue

                    dbUpsSftpLeadTnInputShipmentFactory.create(
                        session = session,
                        trackingCode = shipment.trackingCode!!,
                        shipmentToken = shipment.token,
                        dueAt = now,
                    )
                }
            }
        }

        return JobRun.done()
    }

    private fun getUpsAccountNumbers(): Set<String> {
        return UpsServiceAccount.entries.mapNotNullToSet {
            secretConfigVars.getSecret(it.accountNumber)?.unsafelyDecode()
        }
    }

    private fun String?.isSwfTrackingCode(upsAccountNumbers: Set<String>): Boolean {
        return upsAccountNumbers.any {
            this?.uppercase()?.drop(2)?.startsWith(it.uppercase()) == true
        }
    }
}
