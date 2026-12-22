package com.faire.catalogs.products.wholesale

import com.faire.catalogs.products.wholesale.jobs.PublishProductOptionWholesalePriceChangedEventJob
import com.faire.core.event.EventPublisher
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.ProductOptionWholesalePriceChangedEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PRICING)
internal class PublishProductOptionWholesalePriceChangedEventJobHandler @Inject constructor(
    private val eventPublisher: EventPublisher,
) : JobHandler<PublishProductOptionWholesalePriceChangedEventJob> {
    override fun handle(job: PublishProductOptionWholesalePriceChangedEventJob): JobRun {
        eventPublisher.publish(
            ProductOptionWholesalePriceChangedEvent(
                productOptionToken = job.productOptionToken,
                priceRegion = job.priceRegion,
                oldWholesalePriceCents = job.oldWholesalePriceCents,
                newWholesalePriceCents = job.newWholesalePriceCents,
                currencyCode = job.currencyCode,
            ),
        )
        return JobRun.done()
    }
}
