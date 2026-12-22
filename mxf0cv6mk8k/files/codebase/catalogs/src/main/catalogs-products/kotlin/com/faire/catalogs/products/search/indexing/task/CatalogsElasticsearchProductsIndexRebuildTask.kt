package com.faire.catalogs.products.search.indexing.task

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.elasticsearch.indexer.ElasticsearchIndexType
import com.faire.search.elasticsearch.indexmanagement.ElasticsearchIndexRebuildTask
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchProductsIndexRebuildTask @Inject constructor() : ElasticsearchIndexRebuildTask() {
    override val indexType: ElasticsearchIndexType = ElasticsearchIndexType.PRODUCTS
}
