package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateTransition.Result
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductQueries
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionState.ARCHIVED
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val PBC_STATES_TO_UPDATE = setOf(
    ProductBasedCollectionState.PUBLISHED,
)

@Singleton
@TagProductArea(ProductArea.APPAREL_COLLECTIONS)
internal class SyncProductBasedCollectionJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
) : JobHandler<SyncProductBasedCollectionJob> {
    override fun handle(job: SyncProductBasedCollectionJob): JobRun {
        val productToken = job.productToken
        val staleProductBasedCollectionInfo = transactor.callReplicaReadOnly { session ->
            val itemTokens = ProductBasedCollectionItemQueries.findItemsToDeleteByProductToken(
                session = session,
                productToken = productToken,
                type = COLLECTION,
            )
            val productBasedCollectionTokens = ProductBasedCollectionQueries.findAllPublishedCollectionTokensForProducts(
                session = session,
                productTokens = setOf(productToken),
            )
            val brandToken = ProductQueries.findByToken(session, job.productToken).brandToken
            StaleProductBasedCollectionInfo(
                itemTokens = itemTokens,
                productBasedCollectionTokens = productBasedCollectionTokens,
                brandToken = brandToken,
            )
        }

        if (staleProductBasedCollectionInfo.itemTokens.isEmpty()) return JobRun.done()

        transactor.callPrimary { session ->
            val dbProductBasedCollectionItemsToDelete = ProductBasedCollectionItemQueries.findByTokens(
                session = session,
                tokens = staleProductBasedCollectionInfo.itemTokens,
            )
            ProductBasedCollectionQueries.deleteAllOptions(
                session = session,
                ids = dbProductBasedCollectionItemsToDelete.flatMap { it.options }.map { it.id },
            )
            for (dbProductBasedCollectionItem in dbProductBasedCollectionItemsToDelete) {
                session.delete(dbProductBasedCollectionItem)

                val pbc = dbProductBasedCollectionItem.productBasedCollection ?: continue
                archiveCollectionIfAllItemsInactive(session, pbc)
            }
        }

        for (productBasedCollectionToken in staleProductBasedCollectionInfo.productBasedCollectionTokens) {
            jobPublisher.publish(RetailerBrandInsightNewProductBasedCollectionJob(productBasedCollectionToken))
        }
        return JobRun.done()
    }

    private fun archiveCollectionIfAllItemsInactive(
        session: WriteSession,
        dbProductBasedCollection: DbProductBasedCollection,
    ) {
        // if a pbc has other active items _or_ the state is not one of [PBC_STATES_TO_UPDATE], we don't set the
        // pbc to be ARCHIVED. This prevents the pbc from being archived prematurely or changing already DRAFT pbc's.
        if (dbProductBasedCollection.getActiveItems().isNotEmpty() ||
            dbProductBasedCollection.state !in PBC_STATES_TO_UPDATE
        ) {
            return
        }

        val checkedTransition = ProductBasedCollectionStateMachine.checkTransition(dbProductBasedCollection, ARCHIVED)
        when (checkedTransition.result) {
            is Result.Invalid -> error("Invalid PBC State Transition")
            Result.Valid -> dbProductBasedCollection.state = ARCHIVED
        }

        session.update(dbProductBasedCollection)
    }

    private data class StaleProductBasedCollectionInfo(
        val itemTokens: List<Token<PRODUCT_BASED_COLLECTION_ITEM>>,
        val productBasedCollectionTokens: List<Token<PRODUCT_BASED_COLLECTION>>,
        val brandToken: Token<BRAND>,
    )
}
