package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCategoryTreeNodeProduct
import com.faire.carts.persistence.DbCategoryTreeNodeProductTable
import com.faire.catalogs.categories.CategoryTreeNodeProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CategoryTreeNodeProductEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCategoryTreeNodeProduct,
        CategoryTreeNodeProductEvent,
        CategoryTreeNodeProductEventConsumer.EntityKey,
        >() {

    internal data class EntityKey(
        val productToken: Token<PRODUCT>,
        val categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    )

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<EntityKey>,
    ): Map<EntityKey, DbCategoryTreeNodeProduct> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbCategoryTreeNodeProductTable) { treeNodeProduct ->
                    addOr(
                        *chunk.map { key ->
                            and(
                                eq(treeNodeProduct.cid.productToken, key.productToken),
                                eq(treeNodeProduct.cid.categoryTreeNodeToken, key.categoryTreeNodeToken),
                            )
                        }.toTypedArray(),
                    )
                }.list()
            }
            .associateBy { dbEntity -> toEntityKey(session, dbEntity) }
    }

    override fun toEntityKey(event: CategoryTreeNodeProductEvent): EntityKey = EntityKey(
        event.productToken,
        event.categoryTreeNodeToken,
    )

    private fun toEntityKey(session: ReadSession, dbEntity: DbCategoryTreeNodeProduct): EntityKey = EntityKey(
        dbEntity.cid.productToken,
        dbEntity.cid.categoryTreeNodeToken,
    )
}
