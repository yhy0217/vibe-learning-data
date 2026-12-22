package com.faire.core.event.e2e

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.event.AllEventConsumers
import com.faire.core.lifecycle.FaireLifecycleIdleService
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.google.gson.Gson
import com.google.inject.Injector
import com.google.inject.Key
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import java.io.File

private val logger = Logger.getLogger(ProductArea.E2E)

private const val FILE_PATH = "/backend-data/e2e_events.json"
private val FALLBACK_E2E_SERVICE_NAME = ServiceName("test")

/**
 * This listener is only used for E2E testing for non-backend services.
 * In order to seed the service database during E2E, we record the events triggered by backend when seeding its data in
 * a file, then this listener will read the events from the file and replay them on the service. The events are recorded
 * in the file by [com.faire.E2ETest.E2EEventBus].
 *
 * The backend data is seeded via the test [com.faire.E2ETest]. The service is not running at that time, so the data
 * does not get automatically replicated.
 */
@Singleton
internal class E2EStartupEventListener @Inject constructor(
    gson: Gson,
    private val injector: Injector,
    awsRegion: AwsRegion,
    private val allEventConsumers: AllEventConsumers,
) : FaireLifecycleIdleService() {
    private var jsonFile = File(FILE_PATH)
    private val serviceName: ServiceName by lazy {
        injector.getExistingBinding(Key.get(ServiceName::class.java))
            ?.provider
            ?.get()
            ?: FALLBACK_E2E_SERVICE_NAME
    }
    private val e2eEventRecorder by lazy { E2EEventRecorder(gson, jsonFile, serviceName, awsRegion) }

    @Trace
    override fun startService() {
        if (!jsonFile.exists()) {
            logger.info("E2EStartupEventListener: e2e json file not found, exiting....")
            return
        }

        logger.info("E2EStartupEventListener: starting....")

        e2eEventRecorder.read { eventStreamName, event ->
            val consumersProvider = allEventConsumers[eventStreamName]
            for (consumer in consumersProvider.getSingleEventConsumers()) {
                logger.info("E2EStartupEventListener: consuming event: $event")
                consumer.consume(event)
            }

            for (consumer in consumersProvider.getBatchEventConsumers()) {
                logger.info("E2EStartupEventListener: consuming event: $event")
                consumer.consumeBatch(listOf(event))
            }
        }
    }

    @VisibleForTesting
    fun setFilePath(filePath: String) {
        this.jsonFile = File(filePath)
    }
}
