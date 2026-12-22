package com.faire.carts.issues.auto_resolution

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CreateAutoResolutionTicketsJobHandler @Inject constructor(
    private val brandCartResolutionTicketManager: BrandCartResolutionTicketManager,
) : JobHandler<CreateAutoResolutionTicketsJob> {
    override fun handle(job: CreateAutoResolutionTicketsJob): JobRun {
        brandCartResolutionTicketManager.createTicketsForBrandCarts(job.brandCartTokens)

        return JobRun.done()
    }
}
