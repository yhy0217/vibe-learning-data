package com.faire.catalogs.products

import com.faire.catalogs.products.jobs.UpdateProductVariationAttributeValuesJob
import com.faire.catalogs.products.service.UpdateProductVariationAttributeValuesHelper
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.utils.isThrowableCauseDbContention
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.OptimisticLockException

/**
 * Handler for [UpdateProductVariationAttributeValuesJob].
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class UpdateProductVariationAttributeValuesJobHandler @Inject constructor(
    private val updateProductVariationAttributeValuesHelper: UpdateProductVariationAttributeValuesHelper,
) : JobHandler<UpdateProductVariationAttributeValuesJob> {
    override fun handle(job: UpdateProductVariationAttributeValuesJob): JobRun {
        try {
            updateProductVariationAttributeValuesHelper.updateProductVariationAttributeValues(
                productToken = job.productToken,
                attributeSetVersion = job.attributeSetVersion,
            )
        } catch (ex: IllegalStateException) {
            return JobRun.skip(ex.message)
        } catch (ex: OptimisticLockException) {
            // Application-level optimistic lock detected version mismatch
            return JobRun.skip("Optimistic lock version mismatch: ${ex.message}")
        } catch (ex: Exception) {
            // Database-level contention (e.g., CockroachDB serialization conflict on the lock row)
            // means another transaction modified the lock, which is semantically equivalent to a
            // version mismatch - the job should skip rather than retry.
            if (isThrowableCauseDbContention(ex)) {
                return JobRun.skip("Database contention on lock row: ${ex.message}")
            }
            throw ex
        }
        return JobRun.done()
    }
}
