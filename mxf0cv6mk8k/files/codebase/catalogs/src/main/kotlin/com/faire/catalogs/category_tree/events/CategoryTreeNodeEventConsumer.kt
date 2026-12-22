package com.faire.catalogs.category_tree.events

import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksJob
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.categories.CategoryTreeNodeEvent
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) :
    ExposedReplicatedEntityEventConsumer<DbCatalogCategoryTreeNode, CategoryTreeNodeEvent>() {
    override fun shouldConsume(event: CategoryTreeNodeEvent): Boolean {
        return event.categoryTreeName == FAIRE_CATEGORY_TREE
    }

    override fun syncDbEntities(
        session: WriteSession,
        dbEntity: DbCatalogCategoryTreeNode,
        event: CategoryTreeNodeEvent,
        isUpdate: Boolean,
    ) {
        val wasDeleted = dbEntity.deleted
        super.syncDbEntities(session, dbEntity, event, isUpdate)
        if (event.deleted && !wasDeleted) {
            jobPublisher.publish(DeleteCategoryTreeNodeProductLinksJob(event.token))
        }
    }
}
