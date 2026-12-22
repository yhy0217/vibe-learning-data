// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.actions.definitions.client.CatalogsServiceMigratingBulkProductEditorApisClientModule
import com.faire.catalogs.client.CatalogsLeadTimeServiceClientModule
import com.faire.catalogs.client.CatalogsServiceClientModule
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.core.env.Env
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.FaireExecutors.WorkRejectionPolicy.CALLER_RUNS
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.newWireFilterDisablerMapBinder
import com.faire.persistence.HibernateModule
import com.faire.prepack.PrePacksModule
import com.faire.product.ProductSettings.BULK_UPDATE_PRODUCT_LIFECYCLE_STATE_EXECUTOR_THREAD_POOL_SIZE
import com.faire.product.api.AdminProductApi
import com.faire.product.api.BrandProductsApi
import com.faire.product.api.InternalProductApi
import com.faire.product.api.ProductApi
import com.faire.product.api.ProductApiV2Module
import com.faire.product.api.ProductPageMoreFromBrandApi
import com.faire.product.attribute_coverage.BrandProductAttributeCoverageModule
import com.faire.product.customization_fields.CustomizationFieldsAnnouncementBannerModule
import com.faire.product.delisting.BackendProductDelistingModule
import com.faire.product.health_metrics.ProductsInfraHealthMetadataModule
import com.faire.product.inventory.ProductOptionInventoryQueryableFetcher
import com.faire.product.inventory.RealProductOptionInventoryQueryableFetcher
import com.faire.product.listing_quality.ProductListingQualityModule
import com.faire.product.purchasability.LogProductPurchasabilityJobModule
import com.faire.product.purchasability.ProductPurchasabilityListenerModule
import com.faire.product.purchasability.ProductPurchasabilityRecorderModule
import com.faire.product.purchasability.ProductPurchasabilityWriterModule
import com.faire.product.restrictions.ProductGeoRestrictionRulesDataLoaderModule
import com.faire.product.taxonomy.BackendProductTaxonomyModule
import com.faire.product.taxonomy_predictor.BackendProductTaxonomyPredictorModule
import com.faire.product.translation.BackendProductLocalizationKeyIndexBackfill
import com.faire.product.translation.BackendProductLocalizationKeyIndexModule
import com.faire.product.translation.BackendProductUserTranslationFetcherModule
import com.faire.product.wire.response_filters.ProductPageMiniShopWireFilterDisabler
import com.faire.product.wire.response_filters.ProductWireFiltersModule
import com.faire.product.wire.response_filters.RealProductPageMiniShopWireFilterDisabler
import com.faire.product_based_collections.BackendProductBasedCollectionsModule
import com.faire.product_catalogs.ProductCatalogsModule
import com.faire.product_restrictions.CoreProductGeoRestrictionsModule
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LeanProductTile
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.settings.Settings
import com.faire.webserver.JerseyResourceModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import org.hibernate.event.spi.EventType
import java.util.concurrent.ExecutorService

object BackendProductsModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsServiceRPCInventoryClientModule)
        install(ProductListingQualityModule)
        install(BackendProductTaxonomyModule)
        install(BackendProductTaxonomyPredictorModule)
        install(BackInStockModule)
        install(BackendProductUserTranslationFetcherModule)
        install(BackendProductLocalizationKeyIndexModule)
        install(BrandProductAttributeCoverageModule)
        install(CustomizationFieldsAnnouncementBannerModule)

        install(BackendProductsCacheModule)
        install(BackendDynamoLocalizedProductLoaderModule)
        bind<DefaultBrandPriceService.DataLoader>().to<BackendDefaultBrandPriceServiceDataLoader>()
        install(ProductTaxProfileReaderModule)
        install(ProductCreationSourceTrackerModule)
        install(EnhancedProductFetcherDataLoaderModule)
        install(ProductGeoRestrictionRulesDataLoaderModule)

        install(ProductPurchasabilityWriterModule)
        install(ProductsReadServiceModule)
        install(BackendProductPromoMessagesModule)
        install(ProductArrangementModule)
        install(BackendProductOptionPriceProviderModule)
        install(ProductInformationEnhancerModule)
        bind<ProductOptionInventoryQueryableFetcher>().to<RealProductOptionInventoryQueryableFetcher>()

        bind<ProductPageMiniShopWireFilterDisabler>().to<RealProductPageMiniShopWireFilterDisabler>()
        binder().newWireFilterDisablerMapBinder().apply {
            addBinding(LeanProductTile::class.java).to<ProductPageMiniShopWireFilterDisabler>()
            addBinding(LeanProductTile.Brand::class.java).to<ProductPageMiniShopWireFilterDisabler>()
            addBinding(LeanProductTile.LeanProduct::class.java).to<ProductPageMiniShopWireFilterDisabler>()
            addBinding(LayoutElement::class.java).to<ProductPageMiniShopWireFilterDisabler>()
            addBinding(RenderableProductTile::class.java).to<ProductPageMiniShopWireFilterDisabler>()
        }

        install(ProductCatalogsModule)

        install(CatalogsServiceClientModule)
        install(CatalogsLeadTimeServiceClientModule)
        install(CatalogsServiceMigratingBulkProductEditorApisClientModule)

        install(BackendProductBasedCollectionsModule)
        install(ProductsInfraHealthMetadataModule)

        install(ProductWireFiltersModule)

        install(BackendProductCatalogsReplicationModule)

        install(ProductPurchasabilityListenerModule)
        install(ProductSharedAttributesListenerModule)
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<RecalculateTaxOnBrandOrdersHibernateListener>(EventType.POST_INSERT, EventType.POST_UPDATE)
                install(ProductLifecycleStateChangeHibernateModule)
                bindListener<DismissBackInStockNotificationListener>(EventType.POST_UPDATE)
            }
        })

        install(ProductPurchasabilityRecorderModule)
        install(ProductApiV2Module)

        install(
            object : JerseyResourceModule() {
                override fun configure() {
                    bindResource<BrandProductsApi>()
                    bindResource<AdminProductApi>()
                    bindResource<ProductApi>()
                    bindResource<ProductPageMoreFromBrandApi>()
                    bindResource<InternalProductApi>()
                }
            },
        )

        install(
            AmazonSqsQueueConfig
                .builder<BackInStockJob>()
                .queueName("products-back-in-stock")
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .handlerClass<BackInStockJobHandler>()
                .buildModule(),
        )
        install(LogProductPurchasabilityJobModule)
        install(
            AmazonSqsQueueConfig
                .builder<DismissBackInStockNotificationJob>()
                .queueName("dismiss-back-in-stock-notification")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<DismissBackInStockNotificationJobHandler>()
                .buildModule(),
        )

        install(EventPublisherModule.create<ProductLifecycleStateChangeEvent>())
        install(ProductLifecycleStateChangeConsumerModule)
        install(SingleEventConsumerModule.create<TaxonomyPredictionReviewRequestEventConsumer>())

        install(BackfillModule.create<UpdateBrandRegionMinimumCurrencyBackfill>())
        install(BackfillModule.create<BackendProductLocalizationKeyIndexBackfill>())

        install(BackendProductDelistingModule)
        install(PrePacksModule)
        install(CoreProductsPersistenceModule)
        install(CoreProductGeoRestrictionsModule)

        @Provides
        @Singleton
        @ForBulkUpdateProductLifecycleState
        fun provideBulkUpdateProductLifecycleStateExecutor(
            faireExecutors: FaireExecutors,
            env: Env,
            settings: Settings,
        ): ExecutorService {
            val executorName = "bulk-update-product-lifecycle-state-executor"
            val threadPoolSize = settings.get(BULK_UPDATE_PRODUCT_LIFECYCLE_STATE_EXECUTOR_THREAD_POOL_SIZE)

            return if (env.isTest) {
                faireExecutors.newDirectExecutorService(executorName)
            } else {
                faireExecutors.newFixedThreadPool(
                    executorServiceName = executorName,
                    threadPoolSize = threadPoolSize,
                    maxThreadPoolQueueSize = threadPoolSize,
                    workRejectionPolicy = CALLER_RUNS,
                )
            }
        }
    }
}
