package com.faire.misk

import com.faire.core.env.AwsRegion
import com.faire.core.env.AwsRegionProviderModule
import com.faire.core.env.ConfigVars
import com.faire.core.env.ContainerType
import com.faire.core.env.ContainerTypeModule
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.Env
import com.faire.core.env.EnvModule
import com.faire.core.inject.getInstance
import com.faire.core.logging.Logger
import com.faire.core.logging.logback.LogbackBootstrap
import com.faire.core.time.Clock
import com.faire.misk.logging.FaireMiskLogMetadataEnhancer
import com.google.gson.Gson
import com.google.inject.Guice
import com.google.inject.Module
import misk.config.Config
import misk.config.MiskConfig

inline fun <reified M : Module> createAppModule(
    moduleConstructor: (DeploymentContext) -> M,
): M {
    LogbackBootstrap.install()

    val deployment = getDeploymentFromEnvironmentVariable()
    val envInjector = Guice.createInjector(ContainerTypeModule(), EnvModule(), AwsRegionProviderModule)
    val containerType = envInjector.getInstance<ContainerType>()
    val configVars = envInjector.getInstance<ConfigVars>()
    val logToDatadog = configVars.getString(CoreConfigKey.DOGSTATSD_HOST_IP).isNotEmpty() ||
        configVars.getString(CoreConfigKey.DOGSTATSD_SOCKET).isNotEmpty()

    Logger.setInstances(
        env = envInjector.getInstance<Env>(),
        clock = Clock(),
        gson = Gson(),
        externalLoggerFactories = setOf(),
        logMetadataEnhancer = FaireMiskLogMetadataEnhancer(),
        logToDatadog = logToDatadog,
    )

    return moduleConstructor.invoke(
        DeploymentContext(
            deployment = deployment,
            containerType = containerType,
            region = envInjector.getInstance<AwsRegion>(),
        ),
    )
}

inline fun <reified M : Module, reified C : Config> createAppModule(
    moduleConstructor: (DeploymentContext, C) -> M,
    appName: String,
): M {
    return createAppModule { deploymentContext ->
        moduleConstructor.invoke(
            deploymentContext,
            MiskConfig.load(appName, deploymentContext.deployment),
        )
    }
}
