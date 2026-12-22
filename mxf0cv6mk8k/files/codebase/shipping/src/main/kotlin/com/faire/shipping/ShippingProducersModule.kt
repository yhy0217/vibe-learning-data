package com.faire.shipping

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.CARRIER_RATES_WITH_DTFS_BILLED_TO_FAIRE_EXECUTOR_THREAD_POOL_SIZE
import com.faire.shipments.producers.CarrierRatesGraph
import com.faire.shipments.producers.CarrierRatesGraphImplementation
import com.faire.shipments.qualifiers.CarrierRatesGraphExecutor
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

internal object ShippingProducersModule : KAbstractModule() {
    override fun configure() {
        bind<CarrierRatesGraph>().to<CarrierRatesGraphImplementation>()
    }

    @Provides
    @Singleton
    @CarrierRatesGraphExecutor
    internal fun provideCarrierRatesGraphExecutor(
        faireExecutors: FaireExecutors,
        env: Env,
        settings: Settings,
    ): ExecutorService {
        val executorName = "shipping-migrating-carrier-rate-fetcher-graph-executor"

        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(executorName)
        } else {
            val threadPoolSize = settings.get(CARRIER_RATES_WITH_DTFS_BILLED_TO_FAIRE_EXECUTOR_THREAD_POOL_SIZE)

            faireExecutors.newFixedThreadPool(
                executorServiceName = executorName,
                threadPoolSize = threadPoolSize,
                maxThreadPoolQueueSize = 2 * threadPoolSize,
                workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.CALLER_RUNS,
            )
        }
    }
}
