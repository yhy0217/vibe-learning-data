package com.faire.catalogs.category_tree

import com.faire.catalogs.category_tree.events.CategoryTreeNodeEventConsumer
import com.faire.catalogs.category_tree.events.CategoryTreeNodeLocalizedDataEventConsumer
import com.faire.catalogs.category_tree.events.CategoryTreeNodeTaxonomyTypeEventConsumer
import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksChunkJob
import com.faire.catalogs.category_tree.jobs.DeleteCategoryTreeNodeProductLinksJob
import com.faire.catalogs.category_tree.jobs.handlers.DeleteCategoryTreeNodeProductLinksChunkJobHandler
import com.faire.catalogs.category_tree.jobs.handlers.DeleteCategoryTreeNodeProductLinksJobHandler
import com.faire.catalogs.category_tree.persistence.entities.CatalogsCategoryTreePersistenceModule
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryNavigationCriteria
import com.faire.categories.CategoryNavigationCriteriaEvent
import com.faire.categories.CategoryTreeNodeBrandEvent
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule

object CatalogsCategoryTreeModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsCategoryTreePersistenceModule)
        install(
            AmazonSqsQueueConfig
                .builder<DeleteCategoryTreeNodeProductLinksJob>()
                .queueName("delete-category-tree-node-product-links")
                .consumersPerWorker(1)
                .handlerClass<DeleteCategoryTreeNodeProductLinksJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<DeleteCategoryTreeNodeProductLinksChunkJob>()
                .queueName("delete-category-tree-node-product-links-chunk")
                .consumersPerWorker(1)
                .handlerClass<DeleteCategoryTreeNodeProductLinksChunkJobHandler>()
                .buildModule(),
        )

        install(EventPublisherModule.create<CategoryTreeNodeBrandEvent>())
        install(SingleEventConsumerModule.create<CategoryTreeNodeEventConsumer>())
        install(SingleEventConsumerModule.create<CategoryTreeNodeLocalizedDataEventConsumer>())
        install(SingleEventConsumerModule.create<CategoryTreeNodeTaxonomyTypeEventConsumer>())
        install(
            SingleEventConsumerModule.create<
                ExposedReplicatedEntityEventConsumer<
                    DbCatalogCategoryNavigationCriteria,
                    CategoryNavigationCriteriaEvent,
                    >,
                >(
                productArea = ProductArea.NAVIGATION_INFRASTRUCTURE,
            ),
        )
    }
}
