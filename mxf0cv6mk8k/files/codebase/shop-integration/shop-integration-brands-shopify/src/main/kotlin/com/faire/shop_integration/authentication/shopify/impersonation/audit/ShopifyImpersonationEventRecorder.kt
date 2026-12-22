package com.faire.shop_integration.authentication.shopify.impersonation.audit

import com.faire.api.ApiException.Companion.forbidden
import com.faire.core.env.Env
import com.faire.core.firehose.BatchedKinesisFirehoseRecorder
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.settings.Settings
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.streamNamesEnabledInSandbox
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.streamNamesEnabledOnPrerelease
import com.faire.vendor.amazon.KinesisFirehoseSettings
import com.faire.vendor.amazon.NoOpKinesisFirehoseClient
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import com.faire.shop_integration.proto.ShopifyImpersonationEvent as ShopifyImpersonationEventProto

private const val ASYNC_RECORD_FAILURE_SLOW_LOG_KEY = "shopify-impersonation-async-record"
private val ACK_TIMEOUT: Duration = Duration.ofSeconds(5)

private val logger = Logger.getLogger(ProductArea.FAIRESYNC_INTEGRATION_SHOPIFY)
private val slowLogger = SlowLogger(logger)

private val DELIVERY_STREAM_NAME = DeliveryStreamName.withProduction(
    KinesisFirehoseClient.SHOPIFY_IMPERSONATION_EVENTS,
)

internal object ShopifyImpersonationEventRecorderModule : KAbstractModule() {
    override fun configure() {
        install(FirehoseRecorderModule<ShopifyImpersonationEvent, ShopifyImpersonationBatchedFirehoseRecorder>())
    }
}

@Singleton
internal class ShopifyImpersonationEventRecorder(
    private val kinesisFirehoseClient: KinesisFirehoseClient,
    private val env: Env,
    private val disabledStreams: () -> Collection<String>,
    private val emitAndAwaitAck: (ShopifyImpersonationEvent) -> Unit,
    private val emitAsync: (ShopifyImpersonationEvent) -> Unit,
) {
    @Inject
    internal constructor(
        kinesisFirehoseClient: KinesisFirehoseClient,
        env: Env,
        settings: Provider<Settings>,
        batchedRecorder: ShopifyImpersonationBatchedFirehoseRecorder,
    ) : this(
        kinesisFirehoseClient = kinesisFirehoseClient,
        env = env,
        disabledStreams = { settings.get().get(KinesisFirehoseSettings.FIREHOSE_DISABLED_STREAMS) },
        emitAndAwaitAck = { batchedRecorder.addRecordAndAwaitAck(it, ACK_TIMEOUT) },
        emitAsync = { batchedRecorder.addRecord(it) },
    )

    fun record(event: ShopifyImpersonationEvent) {
        when (event.eventType) {
            ShopifyImpersonationEventProto.EventType.START,
            ShopifyImpersonationEventProto.EventType.WRITE_INTENT,
            ShopifyImpersonationEventProto.EventType.EVENT_TYPE_UNKNOWN,
            -> recordBlocking(event)
            ShopifyImpersonationEventProto.EventType.END,
            ShopifyImpersonationEventProto.EventType.WRITE_RESULT,
            -> recordAsync(event)
        }
    }

    /**
     * Write-ahead gate for the blocking event types: the operation the event announces runs only once that event is
     * durable, so an emit that is refused or throws denies the operation. Recording after the fact would leave an
     * unaudited action behind exactly when the stream is unavailable, which is the case this control exists for.
     */
    fun recordOrDeny(event: ShopifyImpersonationEvent) {
        runCatching { record(event) }.onFailure { failure ->
            logger.error(
                failure,
                "Failed to record a Shopify impersonation ${event.eventType.name} event",
                CustomLogDetails.metadata("sid" to event.sid, "jti" to event.jti),
            )
            throw forbidden("Shopify impersonation ${event.eventType.name} cannot be audited")
        }
    }

    private fun recordBlocking(event: ShopifyImpersonationEvent) {
        val streamName = DELIVERY_STREAM_NAME.getDeliveryStreamName(env)
        requireBlockingDeliveryAvailable(streamName)
        emitAndAwaitAck(event)
        requireBlockingDeliveryAvailable(streamName)
    }

    private fun recordAsync(event: ShopifyImpersonationEvent) {
        try {
            emitAsync(event)
        } catch (e: Exception) {
            slowLogger.error(
                key = ASYNC_RECORD_FAILURE_SLOW_LOG_KEY,
                throwable = e,
                messageSupplier = { "Failed to record Shopify impersonation event" },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "eventType" to event.eventType.name,
                        "jti" to event.jti,
                    )
                },
            )
        }
    }

    private fun requireBlockingDeliveryAvailable(streamName: String) {
        check(kinesisFirehoseClient !is NoOpKinesisFirehoseClient) {
            "Shopify impersonation audit cannot use a no-op Firehose client"
        }
        check(isStreamWritableInEnvironment(streamName)) {
            "Shopify impersonation audit stream is not available in ${env.name}: $streamName"
        }
        check(streamName !in disabledStreams()) {
            "Shopify impersonation audit stream is disabled: $streamName"
        }
    }

    private fun isStreamWritableInEnvironment(streamName: String): Boolean {
        return env.isProduction ||
            env.isTest ||
            ((env.isPrerelease || env.isStaging2Only) && streamName in streamNamesEnabledOnPrerelease) ||
            (env.isSandbox && streamName in streamNamesEnabledInSandbox)
    }
}

@Singleton
internal class ShopifyImpersonationBatchedFirehoseRecorder @Inject internal constructor() :
    BatchedKinesisFirehoseRecorder<ShopifyImpersonationEvent>(DELIVERY_STREAM_NAME)
