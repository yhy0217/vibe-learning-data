package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.TestCatalogsRealElasticsearchModule
import com.faire.catalogs.products.search.index.service.ProductIndex
import com.faire.catalogs.products.search.indexing.backfill.CatalogsElasticsearchProductsBackfill
import com.faire.catalogs.products.search.indexing.task.CatalogsElasticsearchProductsIndexRebuildTask
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.search.elasticsearch.ElasticsearchClusterName
import com.faire.search.elasticsearch.indexer.AbstractElasticsearchIndexRebuildTest
import com.faire.vendor.elastic.elasticsearch.CoreTestElasticsearchIndexCreationModule
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CatalogsElasticsearchProductsIndexRebuildTest :
    AbstractElasticsearchIndexRebuildTest<ProductIndex>() {

    @MiskTestModule
    val module = Modules.combine(
        CoreTestElasticsearchIndexCreationModule,
        TestCatalogsRealElasticsearchModule,
    )

    @Inject
    override lateinit var index: ProductIndex

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    override val clusterToTest: ElasticsearchClusterName = ElasticsearchClusterName.PRIMARY

    override val triggerTask = CatalogsElasticsearchProductsIndexRebuildTask::class

    override val backfillKClass = CatalogsElasticsearchProductsBackfill::class

    override fun populateTestData() {
        // Create a brand and a single published, for-sale product so that the backfill picks it up
        val brand = brandBuilderProvider.get().build()
        productBuilderProvider.get().build(brand)
    }
}
