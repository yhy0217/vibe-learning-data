package com.faire.core.jobqueue.amazonsqs

import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobHandlerProvider
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import com.faire.core.jobqueue.MqJob
import com.google.inject.AbstractModule
import com.google.inject.Binder
import com.google.inject.Key
import com.google.inject.Provider
import com.google.inject.TypeLiteral
import com.google.inject.multibindings.MapBinder
import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
private annotation class QueueNameOwners

/**
 * Installs the queue for publishing and consuming.
 * The queue is created on startup if it doesn't exist.
 */
class AmazonSqsQueueInstallerModule(
    private val config: AmazonSqsQueueConfig<*>,
) : AbstractModule() {
    override fun configure() {
        install(JobQueueEmptyMapBindingsModule)

        val configBinder = configMapBinder(binder())
        configBinder.addBinding(config.jobClass).toInstance(config)
        queueNameOwnersMapBinder(binder()).addBinding(config.queueName).toInstance(config.jobClass)

        val handlersBinder = handlersMapBinder(binder())

        @Suppress("UNCHECKED_CAST")
        val jobHandlerType = TypeLiteral.get(config.handlerClass) as TypeLiteral<out JobHandler<MqJob>>
        @Suppress("UNCHECKED_CAST")
        val jobHandlerGuiceProvider = getProvider(Key.get(jobHandlerType)) as Provider<JobHandler<MqJob>>

        val handlerProvider = JobHandlerProvider(jobHandlerType, jobHandlerGuiceProvider)
        handlersBinder.addBinding(config.queueName).toInstance(handlerProvider)

        val jobsPendingPublishPreprocessorBinder = jobsPendingPublishPreprocessorMapBinder(binder())

        for (preprocessorBinding in config.jobsPendingPublishPreprocessorBindings) {
            preprocessorBinding.invoke(jobsPendingPublishPreprocessorBinder.addBinding(config.jobClass), binder())
        }
    }

    companion object {
        internal fun configMapBinder(binder: Binder): MapBinder<Class<out MqJob>, AmazonSqsQueueConfig<*>> {
            return MapBinder.newMapBinder(
                binder,
                typeLiteral<Class<out MqJob>>(),
                typeLiteral<AmazonSqsQueueConfig<*>>(),
            )
        }

        internal fun queueNameOwnersMapBinder(binder: Binder): MapBinder<String, Class<out MqJob>> {
            return MapBinder.newMapBinder(
                binder,
                typeLiteral<String>(),
                typeLiteral<Class<out MqJob>>(),
                QueueNameOwners::class.java,
            )
        }

        internal fun handlersMapBinder(binder: Binder): MapBinder<String, JobHandlerProvider<*>> {
            return MapBinder.newMapBinder(
                binder,
                typeLiteral<String>(),
                typeLiteral<JobHandlerProvider<*>>(),
                ForSqsConsumers::class.java,
            )
        }

        internal fun jobsPendingPublishPreprocessorMapBinder(binder: Binder):
            MapBinder<Class<out MqJob>, JobsPendingPublishPreprocessor<out MqJob>> {
            return MapBinder
                .newMapBinder(
                    binder,
                    typeLiteral<Class<out MqJob>>(),
                    typeLiteral<JobsPendingPublishPreprocessor<out MqJob>>(),
                )
                .permitDuplicates()
        }
    }
}
