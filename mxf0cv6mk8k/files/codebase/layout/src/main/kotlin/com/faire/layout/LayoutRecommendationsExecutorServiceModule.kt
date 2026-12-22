package com.faire.layout

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.recommendations.recommenders.product.mapper_applier.ForComplementaryProductsFromSameBrandMapperApplier
import com.faire.recommendations.recommenders.product.mapper_applier.RealComplementaryProductsFromSameBrandMapperApplier
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

internal object LayoutRecommendationsExecutorServiceModule : KAbstractModule() {
    @Singleton
    @Provides
    @ForComplementaryProductsFromSameBrandMapperApplier
    fun provideComplementaryProductsFromSameBrandMapperApplierExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newFixedThreadPool(
            executorServiceName = RealComplementaryProductsFromSameBrandMapperApplier.EXECUTOR_SERVICE_NAME,
            threadPoolSize = 16,
        )
    }

    @Singleton
    @Provides
    @Named(PRODUCTS_YOU_MAY_LIKE_KNN_EXECUTOR)
    fun providesProductsYouMayLikeKnnExecutorService(
        faireExecutors: FaireExecutors,
        env: Env,
    ): ExecutorService {
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(PRODUCTS_YOU_MAY_LIKE_KNN_EXECUTOR)
        } else {
            faireExecutors.newVirtualThreadPerTaskExecutor(PRODUCTS_YOU_MAY_LIKE_KNN_EXECUTOR)
        }
    }

    private const val PRODUCTS_YOU_MAY_LIKE_KNN_EXECUTOR = "products-you-may-like-knn-executor"
}
