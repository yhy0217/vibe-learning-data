package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
@Singleton
internal class FaireProductPushAllContentJobFanOut @Inject internal constructor(
    private val transactor: Transactor,
    private val brandLinkScoping: BrandLinkScoping,
    private val jobPublisher: JobPublisher,
    @Named("faireProductPushAllContentBatchSize") private val faireProductPushAllContentBatchSize: Int,
) {
    fun fanOut(job: FaireProductPushAllContentJob): JobRun {
        val initialSyncSettings = transactor.callReplicaReadOnly { session ->
            loadContentSyncSettings(session)
        }

        if (!ContentSyncJobEligibilityEvaluator.hasEnabledSyncTypeFor(job, initialSyncSettings)) {
            return JobRun.skip("Job was enqueued but content sync is not enabled for the requested scope")
        }

        fetchAllPosProductsIdsForContentSyncPaginated { session, posProductIds ->
            val syncSettings = loadContentSyncSettings(session)
            if (!ContentSyncJobEligibilityEvaluator.hasEnabledSyncTypeFor(job, syncSettings)) {
                throw SkipJobException("Product content sync is not enabled for brand")
            }

            val imageSyncJobs = if (ContentSyncJobEligibilityEvaluator.hasEnabledScopedImageField(job, syncSettings)) {
                posProductIds.map { posProductId ->
                    if (job.fields != null) {
                        FaireProductScopedImagesChangedJob(
                            brandLinkToken = brandLinkScoping.brandLinkToken,
                            posProductId = posProductId,
                            fields = job.fields,
                        )
                    } else {
                        FaireProductImagesChangedJob(
                            brandLinkToken = brandLinkScoping.brandLinkToken,
                            posProductId = posProductId,
                            changeSet = null,
                            pushAllImages = true,
                        )
                    }
                }
            } else {
                listOf()
            }
            val contentSyncJobs = if (job.pushImagesOnly != true &&
                ContentSyncJobEligibilityEvaluator.hasEnabledScopedTextField(job, syncSettings)
            ) {
                posProductIds.map { posProductId ->
                    if (job.fields != null) {
                        FaireProductScopedContentChangedJob(
                            brandLinkToken = brandLinkScoping.brandLinkToken,
                            posProductId = posProductId,
                            fields = job.fields,
                        )
                    } else {
                        FaireProductContentChangedJob(
                            brandLinkToken = brandLinkScoping.brandLinkToken,
                            posProductId = posProductId,
                            changeSet = null,
                            pushAllContent = true,
                        )
                    }
                }
            } else {
                listOf()
            }
            jobPublisher.publishInBatch(imageSyncJobs + contentSyncJobs)
        }
        return JobRun.done()
    }

    private fun loadContentSyncSettings(session: ReadSession): BrandProductContentSyncService.ContentSyncSettings {
        val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
        return dbBrandLink.toContentSyncSettings()
    }

    private fun fetchAllPosProductsIdsForContentSyncPaginated(
        posProductIdsOperation: (session: ReadSession, posProductIds: Collection<Id<DbPosProduct>>) -> Unit,
    ) {
        var cursor: Cursor = Cursor.Start
        while (cursor !is Cursor.End) {
            transactor.callReplicaReadOnly { session ->
                val page = getPosProductIdsForContentSyncPage(session, cursor)
                cursor = page.cursor

                posProductIdsOperation(session, page.posProductIds)
            }
        }
    }

    private fun getPosProductIdsForContentSyncPage(session: ReadSession, cursor: Cursor): QueryResults {
        return when (cursor) {
            Cursor.Start -> FaireProductContentSyncQueries.getPaginatingPosProductIdsWithMatchedOptionsFirstPage(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                minId = Id.of(0),
                batchSize = faireProductPushAllContentBatchSize,
            )

            is Cursor.NextPageCursor -> FaireProductContentSyncQueries.getPaginatingPosProductIdsWithMatchedOptionsNextPage(
                session = session,
                nextPageCursor = cursor,
            )

            Cursor.End -> throw IllegalStateException("cannot get page after Cursor.End")
        }
    }
}
