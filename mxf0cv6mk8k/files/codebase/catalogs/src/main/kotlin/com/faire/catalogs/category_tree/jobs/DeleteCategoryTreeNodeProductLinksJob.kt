package com.faire.catalogs.category_tree.jobs

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.jobqueue.MqJob
import com.faire.persistence.Id

internal data class DeleteCategoryTreeNodeProductLinksJob(
    val categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    val lastId: Id<DbCatalogCategoryTreeNodeProduct>? = null,
) : MqJob
