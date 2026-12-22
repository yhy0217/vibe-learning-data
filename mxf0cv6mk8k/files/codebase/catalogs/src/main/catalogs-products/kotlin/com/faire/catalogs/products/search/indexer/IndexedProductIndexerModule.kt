package com.faire.catalogs.products.search.indexer

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.products.search.indexer.backfill.BrandProductSearchIndexBackfill
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductBestsellerCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductCollectionsCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductCoreDataCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductDormantStatusCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductInventoryQuantityCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductInventorySignalsCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductListingQualityIssuesStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductListingQualityRecommendationsStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductPublishReadinessCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductRelativePositionCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductTagsStateCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.IndexedProductWebBridgeCalculator
import com.faire.catalogs.products.search.indexer.calculators.service.ProductOptionFulfillmentStrategyReader
import com.faire.catalogs.products.search.indexer.calculators.service.RealProductOptionFulfillmentStrategyReader
import com.faire.catalogs.products.search.indexer.service.BestsellerBadgeAugmenter
import com.faire.catalogs.products.search.indexer.service.BrandProductTagsAugmenter
import com.faire.catalogs.products.search.indexer.service.CatalogsElasticsearchRebuildStateMachineJobHandler
import com.faire.catalogs.products.search.indexer.service.DormantStatusAugmenter
import com.faire.catalogs.products.search.indexer.service.FulfillmentStrategyAugmenter
import com.faire.catalogs.products.search.indexer.service.IndexedProductAugmenter
import com.faire.catalogs.products.search.indexer.service.IndexedProductAugmenterCollection
import com.faire.catalogs.products.search.indexer.service.InventorySignalsAugmenter
import com.faire.catalogs.products.search.indexer.service.ListingQualityIssuesAugmenter
import com.faire.catalogs.products.search.indexer.service.ListingQualityRecommendationsAugmenter
import com.faire.catalogs.products.search.indexer.service.ProductBasedCollectionsAugmenter
import com.faire.catalogs.products.search.indexer.service.PublishReadinessAugmenter
import com.faire.catalogs.products.search.indexer.service.RealIndexedProductAugmenterCollection
import com.faire.catalogs.products.search.indexer.service.RelativePositionAugmenter
import com.faire.catalogs.products.search.indexer.service.WebBridgeImportJobAugmenter
import com.faire.catalogs.products.search.indexing.backfill.CatalogsElasticsearchProductsBackfill
import com.faire.catalogs.products.search.indexing.task.CatalogsElasticsearchProductsIndexRebuildTask
import com.faire.common.DateTimes
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.search.elasticsearch.indexmanagement.ElasticsearchIndexRebuildModule
import com.faire.search.elasticsearch.indexmanagement.ElasticsearchIndexRebuildStateMachineJob
import com.faire.slack.SlackChannels
import com.faire.tasks.TaskConfiguration

object IndexedProductIndexerModule : KAbstractModule() {
    override fun configure() {
        bind<ProductOptionFulfillmentStrategyReader>().to<RealProductOptionFulfillmentStrategyReader>()

        newMapBinder<CalculatorScope, IndexedProductStateCalculator>().apply {
            addBinding(CalculatorScope.CORE_DATA).to<IndexedProductCoreDataCalculator>()
            addBinding(CalculatorScope.PRODUCT_TAGS).to<IndexedProductTagsStateCalculator>()
            addBinding(CalculatorScope.INVENTORY_UNITS).to<IndexedProductInventoryQuantityCalculator>()
            addBinding(CalculatorScope.INVENTORY_SIGNALS).to<IndexedProductInventorySignalsCalculator>()
            addBinding(CalculatorScope.LISTING_QUALITY_ISSUES)
                .to<IndexedProductListingQualityIssuesStateCalculator>()
            addBinding(CalculatorScope.LISTING_QUALITY_RECOMMENDATIONS)
                .to<IndexedProductListingQualityRecommendationsStateCalculator>()
            addBinding(CalculatorScope.WEB_BRIDGE).to<IndexedProductWebBridgeCalculator>()
            addBinding(CalculatorScope.BESTSELLER).to<IndexedProductBestsellerCalculator>()
            addBinding(CalculatorScope.PRODUCT_COLLECTIONS).to<IndexedProductCollectionsCalculator>()
            addBinding(CalculatorScope.DORMANT_STATUS).to<IndexedProductDormantStatusCalculator>()
            addBinding(CalculatorScope.RELATIVE_POSITION).to<IndexedProductRelativePositionCalculator>()
            addBinding(CalculatorScope.PUBLISH_READINESS).to<IndexedProductPublishReadinessCalculator>()
        }

        bindSet<IndexedProductAugmenter> {
            to<FulfillmentStrategyAugmenter>()
            to<BestsellerBadgeAugmenter>()
            to<BrandProductTagsAugmenter>()
            to<InventorySignalsAugmenter>()
            to<ListingQualityIssuesAugmenter>()
            to<ListingQualityRecommendationsAugmenter>()
            to<WebBridgeImportJobAugmenter>()
            to<ProductBasedCollectionsAugmenter>()
            to<DormantStatusAugmenter>()
            to<RelativePositionAugmenter>()
            to<PublishReadinessAugmenter>()
        }
        bind<IndexedProductAugmenterCollection>().to<RealIndexedProductAugmenterCollection>()

        install(BackfillModule.create<BrandProductSearchIndexBackfill>())
        install(BackfillModule.create<CatalogsElasticsearchProductsBackfill>())

        install(
            ElasticsearchIndexRebuildModule(
                backfillBatchSize = 50,
                backfillNumThreads = 96,
                backfillKClass = CatalogsElasticsearchProductsBackfill::class,
                slackChannel = SlackChannels.SERVICE_CATALOGS,
                taskModule = TaskConfiguration.builder<CatalogsElasticsearchProductsIndexRebuildTask>()
                    .withCronSchedule("0 20 * * *", DateTimes.EASTERN_TIMEZONE)
                    .buildModule(),
            ),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ElasticsearchIndexRebuildStateMachineJob>()
                .queueName("elasticsearch-index-rebuild-statemachine")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<CatalogsElasticsearchRebuildStateMachineJobHandler>()
                .buildModule(),
        )
    }
}
