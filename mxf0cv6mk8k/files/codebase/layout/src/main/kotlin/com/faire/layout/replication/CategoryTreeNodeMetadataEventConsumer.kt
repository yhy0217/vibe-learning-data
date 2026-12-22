package com.faire.layout.replication

import com.faire.categories.CategoryTreeNodeMetadataEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbCategoryTreeNodeMetadata
import com.faire.layout.persistence.DbCategoryTreeNodeMetadataTable
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeMetadataEventConsumer @Inject constructor() :
    BatchReplicatedEntityEventConsumer<
        DbCategoryTreeNodeMetadata,
        CategoryTreeNodeMetadataEvent,
        Token<CATEGORY_TREE_NODE>,
        >() {

    override fun toEntityKey(event: CategoryTreeNodeMetadataEvent): Token<CATEGORY_TREE_NODE> = event.parentToken

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<CATEGORY_TREE_NODE>>,
    ): Map<Token<CATEGORY_TREE_NODE>, DbCategoryTreeNodeMetadata> {
        return entityKeys.flatMap { chunk ->
            session.createYawnCriteria(DbCategoryTreeNodeMetadataTable) { metadata ->
                addIn(metadata.categoryTreeNodeToken, chunk)
            }.list()
        }.associateBy { it.categoryTreeNodeToken }
    }
}
