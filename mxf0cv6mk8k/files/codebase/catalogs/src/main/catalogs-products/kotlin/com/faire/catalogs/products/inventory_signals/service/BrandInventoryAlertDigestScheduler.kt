package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.products.inventory_signals.jobs.MaybeRunBrandInventoryAlertDigestJob
import com.faire.catalogs.products.inventory_signals.service.BrandInventoryAlertDigestConstants.WINDOW_MINUTES
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class BrandInventoryAlertDigestScheduler @Inject constructor(
    private val jobPublisher: JobPublisher,
) : InventoryAlertTransitionListener {

    override fun onTransitionRecorded(session: WriteSession, transition: DbProductInventoryStatusTransition) {
        jobPublisher.publish(
            MaybeRunBrandInventoryAlertDigestJob(brandToken = transition.brandToken),
            Duration.ofMinutes(WINDOW_MINUTES),
        )
    }
}
