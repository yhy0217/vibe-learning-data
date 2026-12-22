package com.faire.carts

import com.faire.carts.availability.CartItemAvailabilityExecutor
import com.faire.carts.issues.auto_resolution.CartItemIssueAutoResolutionModule
import com.faire.carts.issues.auto_resolution.CartItemIssueResolverModule
import com.faire.carts.producers.CartFetcherExecutor
import com.faire.carts.producers.CartUpdateExecutor
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.inalytics.client.ClientEventLoggingExecutor
import com.faire.inalytics.client.InalyticsServiceClientModule.Companion.CLIENT_EVENT_LOGGING_EXECUTOR_NAME
import com.faire.misk.DeploymentContext
import com.faire.misk.FaireMiskServiceModule
import com.faire.misk.persistence.CockroachDbModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_ONLY_VIA_JWT
import com.faire.money.CartsConversionRateRetrieverModule
import com.faire.money.SandboxConversionRateRetrieverModule
import com.faire.producers.migrations.ProducerMigrationModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import misk.config.ConfigModule
import java.util.concurrent.ExecutorService

internal class CartsAppModule(
    private val deploymentContext: DeploymentContext,
    private val config: CartsAppConfig,
) : KAbstractModule() {
    override fun configure() {
        install(ConfigModule.create(CARTS_APP_NAME, config))

        install(
            FaireMiskServiceModule(
                deploymentContext = deploymentContext,
                webConfig = config.web,
                serviceName = CARTS_APP_NAME,
                installNoopStringTranslator = false,
                installTaskPersistenceAndMonitoring = true,
                supportDatabaseRateLimiter = true,
                sessionsMode = READ_ONLY_VIA_JWT,
                installConversionRateModule = false,
            ),
        )

        install(CockroachDbModule())
        install(CartsAppCommonModule(config))

        if (deploymentContext.containerType.isSandbox()) {
            install(SandboxConversionRateRetrieverModule)
        } else {
            install(CartsConversionRateRetrieverModule)
        }

        install(ProducerMigrationModule)
        install(CartItemIssueResolverModule)
        install(CartItemIssueAutoResolutionModule(containerType = deploymentContext.containerType))
    }

    @Provides
    @Singleton
    @ClientEventLoggingExecutor
    internal fun provideClientEventLoggingExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor(CLIENT_EVENT_LOGGING_EXECUTOR_NAME)
    }

    @Provides
    @Singleton
    @CartFetcherExecutor
    fun provideCartFetcherExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor(CART_FETCHER_PRODUCER_GRAPH_EXECUTOR_NAME)
    }

    @Provides
    @Singleton
    @CartUpdateExecutor
    fun provideCartUpdateExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor(CART_UPDATE_PRODUCER_GRAPH_EXECUTOR_NAME)
    }

    @Provides
    @Singleton
    @CartItemAvailabilityExecutor
    fun provideCartItemAvailabilityExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor(CART_ITEM_AVAILABILITY_GRAPH_EXECUTOR_NAME)
    }

    companion object {
        const val CARTS_APP_NAME = "carts"
        const val CART_FETCHER_PRODUCER_GRAPH_EXECUTOR_NAME = "cart-fetcher-producer-graph"
        const val CART_UPDATE_PRODUCER_GRAPH_EXECUTOR_NAME = "cart-update-producer-graph"
        const val CART_ITEM_AVAILABILITY_GRAPH_EXECUTOR_NAME = "cart-item-availability-graph"
    }
}
