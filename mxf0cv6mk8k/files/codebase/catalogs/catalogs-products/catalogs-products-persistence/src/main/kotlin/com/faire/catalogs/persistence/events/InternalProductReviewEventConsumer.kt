package com.faire.catalogs.persistence.events

import com.faire.catalogs.brand.safety.service.ProhibitedProductsLifecycleStateRestorer
import com.faire.catalogs.persistence.replicated.entities.DbCatalogInternalProductReview
import com.faire.catalogs.persistence.service.ProhibitedReviewReversalResolver
import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.InternalProductReviewEvent
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.getByTokens
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val GET_ENTITIES_CHUNK_SIZE = 100

@TagProductArea(ProductArea.BRAND_SAFETY)
@Singleton
internal class InternalProductReviewEventConsumer @Inject constructor(
    private val prohibitedProductsLifecycleStateRestorer: ProhibitedProductsLifecycleStateRestorer,
) : BatchReplicatedEntityEventConsumer<
    DbCatalogInternalProductReview,
    InternalProductReviewEvent,
    Token<INTERNAL_PRODUCT_REVIEW>,
    >() {
    override fun toEntityKey(event: InternalProductReviewEvent): Token<INTERNAL_PRODUCT_REVIEW> = event.token

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<INTERNAL_PRODUCT_REVIEW>>,
    ): Map<Token<INTERNAL_PRODUCT_REVIEW>, DbCatalogInternalProductReview> {
        return entityKeys.chunked(GET_ENTITIES_CHUNK_SIZE)
            .flatMap { chunk -> session.getByTokens<DbCatalogInternalProductReview, _>(chunk) }
            .associateBy { it.token }
    }

    override fun doCreateOrUpdateEntity(
        session: WriteSession,
        dbExistingEntity: DbCatalogInternalProductReview?,
        event: InternalProductReviewEvent,
    ): DbCatalogInternalProductReview {
        val lifecycleStateToRestore = ProhibitedReviewReversalResolver.lifecycleStateToRestore(
            previousReviewState = dbExistingEntity?.state,
            event = event,
        )
        val dbEntity = super.doCreateOrUpdateEntity(session, dbExistingEntity, event)

        if (lifecycleStateToRestore != null) {
            session.addPostCommitTask {
                prohibitedProductsLifecycleStateRestorer.restore(event.productToken, lifecycleStateToRestore)
            }
        }

        return dbEntity
    }
}
