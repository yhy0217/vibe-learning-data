package com.faire.carts.issues

import com.faire.brand.restrictions.BrandCategoryRestrictionsValidator
import com.faire.carts.RestrictedBrandRetriever
import com.faire.carts.issues.auto_resolution.AutoResolutionJob
import com.faire.carts.issues.auto_resolution.AutoResolutionJobHandler
import com.faire.carts.issues.auto_resolution.MarkAutoResolutionAsDeletableJob
import com.faire.carts.issues.auto_resolution.MarkAutoResolutionAsDeletableJobHandler
import com.faire.carts.issues.auto_resolution.MarkStaleCartItemResolutionAsDeletableJob
import com.faire.carts.issues.auto_resolution.MarkStaleCartItemResolutionAsDeletableJobHandler
import com.faire.carts.issues.auto_resolution.MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob
import com.faire.carts.issues.auto_resolution.MaybeMarkAllBrandCartAutoResolutionsAsDeletableJobHandler
import com.faire.carts.validators.CartItemValidatorModule
import com.faire.carts.validators.CartItemsBulkValidatorModule
import com.faire.carts.validators.CartsCartItemsBulkValidatorDataLoadersModule
import com.faire.core.env.ConfigVars
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.inject.DefaultEmptyOptionalSeedDataTransformer
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.RequestInformation
import com.faire.persistence.ForCockroachDb
import com.faire.persistence.HibernateModule
import com.faire.persistence.queryinterceptor.QueryInterceptor
import com.faire.prepack.PrePackQuantitiesFetcher
import com.faire.retailers.restrictions.RealRetailerRestrictionService
import com.faire.retailers.restrictions.RetailerRestrictionService
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.webserver.url_mapping.UrlBinding
import com.google.inject.Provides
import jakarta.inject.Singleton
import misk.scope.SeedDataTransformer
import org.hibernate.event.spi.EventType
import java.util.concurrent.ExecutorService

object CartsCartItemIssuesModule : KAbstractModule() {
    override fun configure() {
        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<CartsCartItemIssueEventListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                    EventType.POST_DELETE,
                )
            }
        })

        bind<BrandCategoryRestrictionsValidator>().to<CartsBrandCategoryRestrictionsValidator>()
        bind<CartItemIssuesRetriever.DataLoader>().to<CartsCartItemIssuesRetrieverDataLoader>()
        bind<CartItemIssuesService>().to<CartsCartItemIssuesService>()
        bindSet<QueryInterceptor>(ForCockroachDb::class.java) {
            to<CartItemIssueDbTiming>()
        }
        bind<PreorderableProductUtils>().to<CartsPreorderableProductUtils>()
        bind<PrePackQuantitiesFetcher.DataLoader>().to<CartsPrePackQuantitiesFetcherDataLoader>()
        bind<RetailerRestrictionService>().to<RealRetailerRestrictionService>()
        bind<RestrictedBrandRetriever.DataLoader>().to<CartsRestrictedBrandRetrieverDataLoader>()

        install(CartsCartItemsBulkValidatorDataLoadersModule)
        install(CartItemsBulkValidatorModule)
        install(CartItemValidatorModule)

        install(
            AmazonSqsQueueConfig
                .builder<IdentifyStaleCartItemsJob>()
                .queueName("identify-stale-cart-items")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<CartsIdentifyStaleCartItemsJobHandler>()
                .jobsPendingPublishPreprocessor<IdentifyStaleCartItemsJobPreprocessor>()
                .defaultConsumerCount(8)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<ForceRefreshCartJob>()
                .queueName("force-refresh-cart")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ForceRefreshCartJobHandler>()
                .jobsPendingPublishPreprocessor<ForceRefreshCartJobPreprocessor>()
                .defaultConsumerCount(4)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<AutoResolutionJob>()
                .queueName("auto-resolve-cart-item-issues")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<AutoResolutionJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<AutoResolutionJob>>()
                .defaultConsumerCount(12)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MarkAutoResolutionAsDeletableJob>()
                .queueName("mark-auto-resolution-as-deletable")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MarkAutoResolutionAsDeletableJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<MarkAutoResolutionAsDeletableJob>>()
                .defaultConsumerCount(4)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<MarkStaleCartItemResolutionAsDeletableJob>()
                .queueName("mark-stale-cart-item-resolution-as-deletable")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MarkStaleCartItemResolutionAsDeletableJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<MarkStaleCartItemResolutionAsDeletableJob>>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob>()
                .queueName("mark-brand-cart-auto-resolutions-as-deletable")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<MaybeMarkAllBrandCartAutoResolutionsAsDeletableJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob>>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        // make sure the new action scopes created in the batch consumer are seeded properly
        bindSet<SeedDataTransformer> {
            toInstance(object : DefaultEmptyOptionalSeedDataTransformer<RequestInformation>() {})
            toInstance(object : DefaultEmptyOptionalSeedDataTransformer<UrlBinding>() {})
        }

        install(EventPublisherModule.create<RecalculateCartItemIssuesEvent>())
        install(
            BatchEventConsumerModule.create<RecalculateCartItemIssuesEventBatchConsumer>(
                batchSize = 30000,
            ),
        )
    }

    @Provides
    @Singleton
    @ForCartItemIssuesEventConsumer
    internal fun providesCartItemIssuesEventConsumerExecutorService(
        faireExecutors: FaireExecutors,
        configVars: ConfigVars,
    ): ExecutorService {
        val threadPoolSize = configVars.getInt(
            CartItemIssuesEventConsumerConfigKey.CART_ITEM_ISSUE_BATCH_EVENT_CONSUMER_THREAD_POOL_SIZE,
        )
        val maxQueueSize = configVars.getInt(
            CartItemIssuesEventConsumerConfigKey.CART_ITEM_ISSUE_BATCH_EVENT_CONSUMER_MAX_THREAD_QUEUE_SIZE,
        )
        return faireExecutors.newNonContextPropagatingFixedThreadPool(
            executorServiceName = "cart-item-issues-event-consumer",
            threadPoolSize = threadPoolSize,
            maxThreadPoolQueueSize = maxQueueSize,
        )
    }
}
