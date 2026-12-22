package com.faire.catalogs.category_tree.jobs

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.core.jobqueue.MqJob
import com.faire.persistence.Id

internal data class DeleteCategoryTreeNodeProductLinksChunkJob(
    val ids: List<Id<DbCatalogCategoryTreeNodeProduct>>,
) : MqJob
