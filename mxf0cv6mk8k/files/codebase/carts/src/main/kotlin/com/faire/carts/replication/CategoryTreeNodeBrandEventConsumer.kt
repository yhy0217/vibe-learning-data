package com.faire.carts.replication

import com.faire.carts.persistence.CategoryTreeNodeBrandId
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCategoryTreeNodeBrand
import com.faire.carts.persistence.DbCategoryTreeNodeBrandTable
import com.faire.categories.CategoryTreeNodeBrandEvent
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CategoryTreeNodeBrandEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<DbCategoryTreeNodeBrand, CategoryTreeNodeBrandEvent, CategoryTreeNodeBrandId>() {
    override fun toEntityKey(event: CategoryTreeNodeBrandEvent): CategoryTreeNodeBrandId {
        return CategoryTreeNodeBrandId(event.brandToken, event.categoryTreeNodeToken)
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<CategoryTreeNodeBrandId>,
    ): Map<CategoryTreeNodeBrandId, DbCategoryTreeNodeBrand> {
        return entityKeys
            .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbCategoryTreeNodeBrandTable) { categoryTreeNodeBrands ->
                    addOr(
                        chunk.map { key ->
                            and(
                                eq(categoryTreeNodeBrands.cid.brandToken, key.brandToken),
                                eq(categoryTreeNodeBrands.cid.categoryTreeNodeToken, key.categoryTreeNodeToken),
                            )
                        },
                    )
                }.list()
            }
            .associateBy { dbEntity -> dbEntity.cid.copy(id = Id.of(0)) }
    }
}
