package com.faire.catalogs.category.events

import com.faire.catalogs.category.jobs.UpdateCategoryTreeNodeProductsJob
import com.faire.category.UpdateProductCategoriesForTaxonomyTypesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.BatchEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DEFAULT_PAGE_SIZE = 500

/**
 * Consume events with a list of taxonomy types that are linked to or linked from
 * category tree nodes so that the categories for all products tagged to this tree can be updated
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
class UpdateProductCategoriesForTaxonomyTypesEventConsumer @Inject internal constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val dataLoader: DataLoader,
) : BatchEventConsumer<UpdateProductCategoriesForTaxonomyTypesEvent> {

    override fun consumeBatch(events: List<UpdateProductCategoriesForTaxonomyTypesEvent>) {
        transactor.callPrimaryReadOnly { session ->
            for (event in events) {
                publishUpdateCategoryTreeNodeProductsJobByTaxonomyTypeToken(session, event.taxonomyTypeTokens)
            }
        }
    }

    fun publishUpdateCategoryTreeNodeProductsJobByTaxonomyTypeToken(
        session: ReadSession,
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
    ) {
        for (taxonomyTypeToken in taxonomyTypeTokens) {
            dataLoader.actOnProductTokensByTaxonomyTypePaginated(
                session = session,
                taxonomyTypeToken = taxonomyTypeToken,
                pageSize = DEFAULT_PAGE_SIZE,
            ) { productTokenAndBrandTokens ->
                val jobsToPublishForValidProductTokens = productTokenAndBrandTokens.map { (productToken, _) ->
                    UpdateCategoryTreeNodeProductsJob(productToken)
                }

                jobPublisher.publishInBatch(jobsToPublishForValidProductTokens)
            }
        }
    }

    interface DataLoader {
        fun actOnProductTokensByTaxonomyTypePaginated(
            session: ReadSession,
            taxonomyTypeToken: Token<TAXONOMY_TYPE>,
            pageSize: Int,
            action: (List<Pair<Token<PRODUCT>, Token<BRAND>>>) -> Unit,
        )
    }
}
