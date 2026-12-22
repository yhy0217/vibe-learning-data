package com.faire.misk

import wisp.deployment.DEVELOPMENT
import wisp.deployment.Deployment
import wisp.deployment.EnvironmentVariableLoader

// because of how Deployment.isReal is defined, sandbox is considered a "real" environment
private val SANDBOX: Deployment = Deployment(
    name = "sandbox",
    isProduction = false,
    isStaging = false,
    isTest = false,
    isLocalDevelopment = false,
)

private val TOOLS: Deployment = Deployment(
    name = "tools",
    isProduction = true,
    isStaging = false,
    isTest = false,
    isLocalDevelopment = false,
)

private val TOOLS2: Deployment = Deployment(
    name = "tools2",
    isProduction = true,
    isStaging = false,
    isTest = false,
    isLocalDevelopment = false,
)

private val PRERELEASE: Deployment = Deployment(
    name = "prerelease",
    isProduction = false,
    isStaging = true,
    isTest = false,
    isLocalDevelopment = false,
)

private val STAGING2: Deployment = Deployment(
    name = "staging2",
    isProduction = false,
    isStaging = true,
    isTest = false,
    isLocalDevelopment = false,
)

private val deployments = mapOf(
    SANDBOX.name to SANDBOX,
    TOOLS.name to TOOLS,
    TOOLS2.name to TOOLS2,
    PRERELEASE.name to PRERELEASE,
    STAGING2.name to STAGING2,
)

// The implementation is based on wisp.deployment.Deployment and uses variables from that file.
fun getDeploymentFromEnvironmentVariable(
    /** The default deployment if ENVIRONMENT is not set */
    defaultDeployment: Deployment = DEVELOPMENT,
    /** Environment Variable loader, use the real version if none supplied */
    environmentVariableLoader: EnvironmentVariableLoader = EnvironmentVariableLoader.real,
): Deployment {
    val environment =
        environmentVariableLoader.getEnvironmentVariableOrDefault("ENVIRONMENT", "").lowercase()
    return deployments[environment]
        ?: wisp.deployment.getDeploymentFromEnvironmentVariable(defaultDeployment, environmentVariableLoader)
}

/**
 * Note that tools cluster is also considered a production environment by this function.
 */
fun Deployment.isProdOrStaging(): Boolean {
    return isProduction || isStaging
}

fun Deployment.isSandbox(): Boolean {
    return this == SANDBOX
}
