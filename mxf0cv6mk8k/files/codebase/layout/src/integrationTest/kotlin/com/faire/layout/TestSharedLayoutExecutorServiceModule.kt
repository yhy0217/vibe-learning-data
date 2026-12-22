package com.faire.layout

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.executors.FaireExecutors
import com.faire.core.misk.inject.KAbstractModule
import com.faire.layout.category_page.ForCatNavInteractionRecorder
import com.faire.layout.category_page.SharedLayoutExecutorServiceModule
import com.google.inject.Module
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

object TestSharedLayoutExecutorServiceModule : Module by Modules.override(SharedLayoutExecutorServiceModule)
    .with(
        object : KAbstractModule() {
            @Singleton
            @Provides
            @ForCatNavInteractionRecorder
            fun providesCatNavInteractionRecorderExecutorService(
                faireExecutors: FaireExecutors,
                env: FakeEnv,
            ): ExecutorService {
                return env.of(Env.TEST) {
                    faireExecutors.newDirectExecutorService("product-cat-nav-api-interaction-recorder")
                }
            }
        },
    )
