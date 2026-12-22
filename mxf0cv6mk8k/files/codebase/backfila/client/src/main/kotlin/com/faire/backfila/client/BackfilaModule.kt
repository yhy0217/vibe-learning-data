package com.faire.backfila.client

import app.cash.backfila.client.BackfilaClientConfig
import app.cash.backfila.client.BackfilaClientNoLoggingSetupProvider
import app.cash.backfila.client.RealBackfillModule
import app.cash.backfila.client.internal.BackfilaClient
import app.cash.backfila.client.s3.ForS3Backend
import app.cash.backfila.client.s3.shim.RealS3Module
import com.amazonaws.services.s3.AmazonS3
import com.faire.backfila.client.internal.BackfilaStartupConfigurator
import com.faire.backfila.client.internal.FaireBackfilaClient
import com.faire.backfila.client.internal.HibernateBackfilaBackendModule
import com.faire.backfila.client.throttle.BackfillBatchThrottlePolicy
import com.faire.backfila.client.throttle.BinlogLagHealthSignal
import com.faire.backfila.client.throttle.DatabaseHealthSignal
import com.faire.backfila.client.throttle.DatabaseThrottler
import com.faire.backfila.client.throttle.DynamoThrottleStateStore
import com.faire.backfila.client.throttle.RealDatabaseThrottler
import com.faire.backfila.client.throttle.ThrottlePolicy
import com.faire.backfila.client.throttle.ThrottleStateStore
import com.faire.core.common.NeverNotify
import com.faire.core.common.NotifyAfter
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.MdcPropagatingExecutorService
import com.faire.core.lifecycle.StartingServiceModule
import com.faire.core.logging.TagProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.datadog.DatadogApi
import com.google.inject.Binder
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder
import com.google.inject.util.Modules
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import java.time.LocalDate
import java.util.concurrent.ExecutorService
import kotlin.reflect.KClass
import kotlin.reflect.jvm.jvmName

class BackfillModule<T : Backfill<*, *, *>> private constructor(
    private val backfillClass: KClass<T>,
) : KAbstractModule() {
    override fun configure() {
        mapBinder(binder()).addBinding(backfillClass.jvmName).toInstance(backfillClass)
    }

    companion object {
        inline fun <reified T : Backfill<*, *, *>> create(): BackfillModule<T> = create(T::class)

        @JvmStatic
        fun <T : Backfill<*, *, *>> create(backfillClass: KClass<T>): BackfillModule<T> {
            verifyBackfillClassHasProperAnnotation(backfillClass)
            return BackfillModule(backfillClass)
        }

        private fun <T : Backfill<*, *, *>> verifyBackfillClassHasProperAnnotation(backfillClass: KClass<T>) {
            val annotations = backfillClass.annotations
            require(annotations.any { it is TagProductArea }) {
                "${backfillClass.simpleName} must be annotated with @TagProductArea"
            }

            val notifyAnnotation = annotations.singleOrNull { it is NotifyAfter || it is NeverNotify }
            requireNotNull(notifyAnnotation) {
                "${backfillClass.simpleName} must be annotated with @NotifyAfter or @NeverNotify"
            }
            if (notifyAnnotation is NotifyAfter) {
                val date = notifyAnnotation.date.trim()
                // This is to verify the date is in proper format
                try {
                    LocalDate.parse(date)
                } catch (_: Exception) {
                    throw IllegalArgumentException("${backfillClass.simpleName} @NotifyAfter date must have yyyy-MM-dd format")
                }
            }
        }
    }
}

private fun mapBinder(binder: Binder): MapBinder<String, KClass<out Backfill<*, *, *>>> = MapBinder.newMapBinder(
    binder,
    object : TypeLiteral<String>() {},
    object : TypeLiteral<KClass<out Backfill<*, *, *>>>() {},
    ForBackfila::class.java,
)

/**
 * Backfila-using applications install this and either [app.cash.backfila.embedded.EmbeddedBackfilaModule]
 * (testing and development) or [com.faire.backfila.client.BackfilaApiModule] (staging and production).
 */
class BackfilaModule(
    private val installLifecycle: Boolean,
) : KAbstractModule() {
    override fun configure() {
        // Create an empty binder in case nothing is bound.
        mapBinder(binder())

        optionalBinder<BackfillPauser>().setDefault().to<NoopBackfillPauser>()

        install(
            Modules.override(
                RealBackfillModule(
                    BackfilaClientConfig(
                        slack_channel = null,
                        connector_type = "",
                        connector_extra_data = "",
                        variant = null,
                    ),
                    BackfilaClientNoLoggingSetupProvider::class,
                ),
            ).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<BackfilaClient>().to<FaireBackfilaClient>()
                    }
                },
            ),
        )

        install(HibernateBackfilaBackendModule)

        bind<ThrottleStateStore>().to<DynamoThrottleStateStore>()
        bind<DatabaseHealthSignal>().to<BinlogLagHealthSignal>()
        bind<ThrottlePolicy>().to<BackfillBatchThrottlePolicy>()
        bind<DatabaseThrottler>().to<RealDatabaseThrottler>()

        // Note this just delegates to Faire's FakeAmazonS3 or real S3 client.
        install(RealS3Module())

        if (installLifecycle) {
            install(StartingServiceModule<BackfilaStartupConfigurator>())
        }
    }

    @Provides
    @Singleton
    @ForBackfila
    internal fun provideBackfilaExecutor(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return MdcPropagatingExecutorService(
            faireExecutors.newCachedThreadPool("backfila-worker"),
        )
    }

    @Provides
    @ForDatabaseThrottler
    internal fun provideThrottleStateDynamoClient(dynamoClient: FaireDynamoDBClient): FaireDynamoDBClient =
        dynamoClient

    @Provides
    @ForDatabaseThrottler
    internal fun provideThrottlerDatadogApi(datadogApi: DatadogApi): DatadogApi = datadogApi

    @Singleton
    @Provides
    @ForBackfila
    internal fun provideMoshi(): Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory()) // Added last for lowest precedence.
        .build()

    @Singleton
    @Provides
    @ForS3Backend
    internal fun provideAmazonS3ForBackfila(amazonS3: AmazonS3): AmazonS3 {
        return amazonS3
    }
}

@Qualifier
annotation class ForBackfila

/** Clients the database throttler reads health from and shares state through. */
@Qualifier
annotation class ForDatabaseThrottler

@Qualifier
annotation class BackfilaSlackChannel

@Qualifier
annotation class BackfilaCallbackUrl
