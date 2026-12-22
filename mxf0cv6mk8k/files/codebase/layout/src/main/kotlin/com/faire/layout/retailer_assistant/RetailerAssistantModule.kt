package com.faire.layout.retailer_assistant

import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private const val EXECUTOR_NAME = "retailer-assistant-products-and-brands"

internal object RetailerAssistantModule : KAbstractModule() {
    override fun configure() {
        bind<RetailerAssistantProductsAndBrandsProducerGraph>()
            .to<RetailerAssistantProductsAndBrandsProducerGraphImplementation>()
    }

    @Provides
    @RetailerAssistantProducerExecutor
    @Singleton
    fun provideRetailerAssistantProducerExecutor(faireExecutors: FaireExecutors, env: Env): ExecutorService {
        return if (env.isTest) {
            faireExecutors.newDirectExecutorService(EXECUTOR_NAME)
        } else {
            faireExecutors.newVirtualThreadPerTaskExecutor(EXECUTOR_NAME)
        }
    }
}
