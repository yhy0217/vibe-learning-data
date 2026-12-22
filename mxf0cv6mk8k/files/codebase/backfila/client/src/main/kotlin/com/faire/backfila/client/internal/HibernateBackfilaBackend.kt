package com.faire.backfila.client.internal

import app.cash.backfila.client.DeleteBy
import app.cash.backfila.client.Description
import app.cash.backfila.client.NoParameters
import app.cash.backfila.client.parseDeleteByDate
import app.cash.backfila.client.spi.BackfilaParametersOperator
import app.cash.backfila.client.spi.BackfillBackend
import app.cash.backfila.client.spi.BackfillRegistration
import com.faire.backfila.client.Backfill
import com.faire.backfila.client.ForBackfila
import com.faire.backfila.client.IdPrimaryKeyCursorAdapter
import com.faire.backfila.client.PrimaryKeyCursorAdapterModule
import com.faire.backfila.client.PrimaryKeyCursorMapper
import com.faire.backfila.client.TokenPrimaryKeyCursorAdapter
import com.faire.backfila.client.throttle.BackfillBatchCheckIn
import com.faire.common.mapToSet
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DbEntity
import com.google.inject.Injector
import com.google.inject.TypeLiteral
import com.squareup.moshi.Types
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.lang.reflect.ParameterizedType
import java.util.concurrent.ExecutorService
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import app.cash.backfila.client.spi.BackfillOperator as SpiBackfillOperator

@Singleton
@TagProductArea(ProductArea.BACKFILA)
@Suppress("TmpClassMustHaveNotifyAfterOrNeverNotifyAnnotation")
internal class HibernateBackfilaBackend @Inject constructor(
    @ForBackfila private val backfills: MutableMap<String, KClass<out Backfill<*, *, *>>>,
    private val injector: Injector,
    private val tracer: Tracer,
    private val configVars: ConfigVars,
    private val batchCheckIn: BackfillBatchCheckIn,
    private val primaryKeyCursorMapper: PrimaryKeyCursorMapper,
    @ForBackfila private val executor: ExecutorService,
) : BackfillBackend {

    override fun create(backfillName: String): SpiBackfillOperator? {
        val backfillClass = backfills[backfillName] ?: return null
        val backfillInstance = injector.getInstance(backfillClass.java)
        return create(backfillInstance)
    }

    internal fun <E : DbEntity, Pkey : Any, Param : Any> create(
        backfill: Backfill<E, Pkey, Param>,
    ): BackfillOperator<E, Pkey, Param> = BackfillOperator(
        tracer,
        configVars,
        batchCheckIn,
        backfill,
        primaryKeyCursorMapper,
        executor,
        BackfilaParametersOperator(parametersClass(backfill::class)),
    )

    override fun backfills(): Set<BackfillRegistration> {
        return backfills.entries.mapToSet { backfill ->
            @Suppress("UNCHECKED_CAST")
            val parametersClass = parametersClass(backfill.value as KClass<out Backfill<*, *, Any>>)

            @Suppress("UNCHECKED_CAST")
            BackfillRegistration(
                name = backfill.key,
                description = backfill.value.findAnnotation<Description>()?.text,
                // Support both a parameter data class and parameters() method while migrating
                parametersClass = if (parametersClass == NoParameters::class) {
                    ParametersFromMethod::class as KClass<Any>
                } else {
                    parametersClass
                },
                deleteBy = backfill.value.findAnnotation<DeleteBy>()?.parseDeleteByDate(),
            )
        }
    }

    private fun <T : Any> parametersClass(backfillClass: KClass<out Backfill<*, *, T>>): KClass<T> {
        // Like MyBackfill.
        val thisType = TypeLiteral.get(backfillClass.java)

        // Like Backfill<E, Id<E>, MyDataClass>.
        val supertype = thisType.getSupertype(Backfill::class.java).type as ParameterizedType

        // Like MyDataClass
        return (Types.getRawType(supertype.actualTypeArguments[2]) as Class<T>).kotlin
    }
}

// Indicator to look at the parameters() method
internal class ParametersFromMethod

internal object HibernateBackfilaBackendModule : KAbstractModule() {
    override fun configure() {
        bindSet<BackfillBackend> {
            to<HibernateBackfilaBackend>()
            to<MovedBackfillFallbackBackend>()
        }
        // Bind default primary key adapters
        install(PrimaryKeyCursorAdapterModule.create(IdPrimaryKeyCursorAdapter))
        install(PrimaryKeyCursorAdapterModule.create(TokenPrimaryKeyCursorAdapter))
    }
}
