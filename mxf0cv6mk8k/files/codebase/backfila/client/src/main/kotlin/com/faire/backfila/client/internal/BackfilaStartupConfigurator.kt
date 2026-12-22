package com.faire.backfila.client.internal

import app.cash.backfila.client.Connectors
import app.cash.backfila.client.HttpConnectorData
import app.cash.backfila.client.internal.BackfilaClient
import app.cash.backfila.client.internal.BackfillOperatorFactory
import app.cash.backfila.client.spi.BackfilaParametersOperator
import app.cash.backfila.client.spi.BackfillBackend
import app.cash.backfila.client.spi.BackfillRegistration
import app.cash.backfila.protos.service.ConfigureServiceRequest
import com.faire.backfila.client.BackfilaCallbackUrl
import com.faire.backfila.client.BackfilaSlackChannel
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.ForBackfila
import com.faire.common.mapToSet
import com.faire.core.env.Env
import com.faire.core.lifecycle.FaireLifecycleIdleService
import com.faire.core.logging.Logger
import com.squareup.moshi.Moshi
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.concurrent.thread

private val logger = Logger.getLogger()

/**
 * Sends backfill metadata to Backfila at application startup. If Backfila is unreachable then
 * this will fail silently and backfills will not be updated until the next time the service starts.
 */
// TODO(mgersh): delete this and use the library version
@Singleton
class BackfilaStartupConfigurator @Inject internal constructor(
    private val backfilaClient: BackfilaClient,
    @ForBackfila private val moshi: Moshi,
    private val backends: Set<BackfillBackend>,
    private val backfillOperatorFactory: BackfillOperatorFactory,
    @BackfilaCallbackUrl private val callbackUrl: String,
    @BackfilaSlackChannel private val slackChannel: String,
    private val env: Env,
) : FaireLifecycleIdleService() {
    /**
     * Tracks whether the upstream Backfila service has been successfully configured. This allows
     * [startService] to be idempotent (re-callable without error) and allows tests to re-trigger
     * configuration via [ensureConfigured] when the initial service-lifecycle startup silently
     * failed — e.g. because [configureBackfills] swallowed an exception, which left
     * `EmbeddedBackfila.serviceData` null and any later `runBackfill` call throwing
     * `"Must register the service before creating a backfill"`.
     */
    @Volatile
    private var configured = false

    /**
     * Runs [startService] if it has not already completed successfully. Safe to call repeatedly
     * — a no-op when configuration already succeeded. Intended to be invoked before each test
     * method via a `TestSetupTeardownHook` so tests are resilient to a one-off startup failure.
     */
    @Synchronized
    fun ensureConfigured() {
        if (configured) return
        startService()
    }

    @Trace
    override fun startService() {
        if (configured) return

        if (env.isSandbox) {
            logger.info("Skipping backfila configurator in sandbox")
            return
        }

        logger.info("Backfila configurator starting")

        val connectorDataAdapter = moshi.adapter(HttpConnectorData::class.java)
        val httpConnectorData = HttpConnectorData(url = callbackUrl)

        // Build a list of registered Backfills from the different client backend implementations.
        val registrations = mutableSetOf<BackfillRegistration>()
        for (backend in backends) {
            val backfills = backend.backfills()
            // Make sure each backfill name is ony registered once in the service.
            val intersection = registrations.map { it.name }.intersect(backfills.mapToSet { it.name })
            require(intersection.isEmpty()) { "Found duplicate registrations: $intersection " }

            registrations.addAll(backfills)
        }

        val request = ConfigureServiceRequest.Builder()
            .backfills(
                registrations.map { registration ->
                    // Different logic because our operator doesn't use new data class parameters yet.
                    if (registration.parametersClass == ParametersFromMethod::class) {
                        val backfill = backfillOperatorFactory.create(registration.name).backfill as Backfill<*, *, *>
                        ConfigureServiceRequest.BackfillData.Builder()
                            .name(registration.name)
                            .description(registration.description)
                            .parameters(backfill.parameters().map { it.toApi() })
                            .delete_by(registration.deleteBy?.toEpochMilli())
                            .build()
                    } else {
                        val parameters = BackfilaParametersOperator.backfilaParametersFromClass(registration.parametersClass)
                        ConfigureServiceRequest.BackfillData.Builder()
                            .name(registration.name)
                            .description(registration.description)
                            .parameters(parameters)
                            .delete_by(registration.deleteBy?.toEpochMilli())
                            .build()
                    }
                },
            )
            .connector_type(Connectors.HTTP)
            .connector_extra_data(connectorDataAdapter.toJson(httpConnectorData))
            .slack_channel(slackChannel)
            .build()

        // No async to avoid test races.
        if (env.isTest) {
            configureBackfills(request)
        } else {
            thread {
                configureBackfills(request)
            }
        }
    }

    private fun configureBackfills(request: ConfigureServiceRequest) {
        try {
            backfilaClient.configureService(request)
            configured = true
            logger.info(
                "Backfila lifecycle listener initialized. Updated backfila with ${request.backfills.size} backfills.",
            )
        } catch (e: Exception) {
            logger.error(e, "Exception making startup call to configure backfila, skipped!")
        }
    }
}
