package com.faire.carts.brand_cart_details

import com.faire.carts.BrandCartDetailsComputer
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class ComputeBrandCartDetailsJobHandler @Inject constructor(
    private val brandCartDetailsComputer: BrandCartDetailsComputer,
) : JobHandler<ComputeBrandCartDetailsJob> {
    override fun handle(job: ComputeBrandCartDetailsJob): JobRun {
        brandCartDetailsComputer.updateBrandCartDetails(
            retailerToken = job.retailerToken,
            brandTokens = job.brandTokens,
            recordDiscrepancies = job.recordDiscrepancies,
        )
        return JobRun.done()
    }
}
