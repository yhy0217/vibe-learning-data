package com.faire.misk

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.google.inject.Guice
import com.google.inject.Module
import com.google.inject.Stage
import misk.MiskApplication
import kotlin.system.exitProcess

private const val STAGE_ENV_VAR = "MISK_GUICE_STAGE"

/**
 * A wrapper class for [MiskApplication] that catches all exceptions, logs them with our custom logger, and exits the
 * process with an error status code. This ensures that the logged messages will be formatted to our standards,
 * improving their readability and making troubleshooting easier.
 *
 * Reads the optional `MISK_GUICE_STAGE` environment variable to choose the Guice [Stage] for the
 * application injector. When unset, upstream [MiskApplication]'s default (`Stage.DEVELOPMENT`) is
 * preserved. Set to `PRODUCTION` per-deployment to eagerly instantiate singletons at startup
 * (matching the monolith's `FaireApp` behaviour in prod-like environments).
 */
class FaireMiskApplication(
    private val productArea: ProductArea,
    vararg modules: Module,
) {
    private val modules: List<Module> = modules.toList()

    fun run(args: Array<String>) {
        try {
            buildMiskApplication().run(args)
        } catch (e: Exception) {
            val logger = Logger.getLogger(productArea)
            logger.error(e, "Uncaught exception")
            exitProcess(-1)
        }
    }

    /**
     * Builds the [MiskApplication] from within [run]'s try/catch. When `MISK_GUICE_STAGE` selects a
     * [Stage] we construct the injector eagerly here via [Guice.createInjector]; doing so inside
     * [run] (rather than in this class's constructor) ensures a `Stage.PRODUCTION` module or
     * eager-singleton failure is caught and logged with the product-area logger — the whole purpose
     * of this wrapper — instead of escaping construction unlogged. When the var is unset we defer to
     * [MiskApplication]'s own lazy injector creation (upstream `Stage.DEVELOPMENT` default), whose
     * failures are likewise surfaced through [MiskApplication.run] inside the same try/catch.
     */
    private fun buildMiskApplication(): MiskApplication {
        val stage = resolveStageFromEnv()
        return if (stage == null) {
            MiskApplication(*modules.toTypedArray())
        } else {
            MiskApplication(Guice.createInjector(stage, modules))
        }
    }
}

private fun resolveStageFromEnv(): Stage? =
    when (val raw = System.getenv(STAGE_ENV_VAR)?.uppercase()) {
        "PRODUCTION" -> Stage.PRODUCTION
        "DEVELOPMENT" -> Stage.DEVELOPMENT
        null, "" -> null
        else -> error("Unknown $STAGE_ENV_VAR: $raw")
    }
