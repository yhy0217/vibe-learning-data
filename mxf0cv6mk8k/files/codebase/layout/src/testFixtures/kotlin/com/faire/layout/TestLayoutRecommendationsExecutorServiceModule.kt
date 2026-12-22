package com.faire.layout

import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.recommendations.recommenders.product.mapper_applier.ForComplementaryProductsFromSameBrandMapperApplier
import com.faire.recommendations.recommenders.product.mapper_applier.RealComplementaryProductsFromSameBrandMapperApplier
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

object TestLayoutRecommendationsExecutorServiceModule : KAbstractModule() {
    @Singleton
    @Provides
    @ForComplementaryProductsFromSameBrandMapperApplier
    internal fun provideComplementaryProductsFromSameBrandMapperApplierExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newDirectExecutorService(
            executorServiceName = RealComplementaryProductsFromSameBrandMapperApplier.EXECUTOR_SERVICE_NAME,
        )
    }
}
