package com.faire.carts.issues.auto_resolution

import com.faire.carts.persistence.DbBrandCartTable
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class MaybeMarkAllBrandCartAutoResolutionsAsDeletableJobHandler @Inject constructor(
    private val autoResolutionRecordManager: AutoResolutionRecordManager,
    private val transactor: Transactor,
) : JobHandler<MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob> {
    override fun handle(job: MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob): JobRun {
        val brandCartHasPositiveQuantity = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.token, job.brandCartToken)

                project(brandCarts.hasPositiveQuantityItem)
            }.uniqueResult()
        } ?: return JobRun.abort("Could not find brand cart with token ${job.brandCartToken}")

        if (brandCartHasPositiveQuantity) {
            return JobRun.skip()
        }

        autoResolutionRecordManager.markResolutionRecordsForBrandCartAsReadyForDeletion(job.brandCartToken)

        return JobRun.done()
    }
}
