package com.faire.core.jobqueue.amazonsqs

import com.google.inject.AbstractModule

/**
 * Installs only the publishing side of the queue: the config-map entry that
 * [com.faire.core.jobqueue.RealJobPublisher] uses to route jobs of [config.jobClass] to
 * [config.queueName], plus the publish-side preprocessor bindings. Does NOT bind the handler
 * in [AmazonSqsQueueInstallerModule.handlersMapBinder], so this queue will not be consumed
 * by SQS pollers in services that install only this module.
 *
 * Use for "publish-only" service modes (e.g. Generic Event Replication cutover) where the queue
 * must accept publishes but consumption is intentionally disabled.
 */
class AmazonSqsQueuePublishOnlyInstallerModule(
    private val config: AmazonSqsQueueConfig<*>,
) : AbstractModule() {
    init {
        // The publishOnly flag is what AmazonSqsInitializer.startConsumers gates on to skip
        // consumer wiring. Constructing this installer with publishOnly=false would route around
        // that gate and silently boot the service with an undrained queue. Force callers through
        // the builder so the flag is set correctly.
        require(config.publishOnly) {
            "AmazonSqsQueueConfig for ${config.queueName} must have publishOnly=true. " +
                "Use AmazonSqsQueueConfig.builder<...>().buildPublishOnlyModule() instead of " +
                "constructing AmazonSqsQueuePublishOnlyInstallerModule directly."
        }
    }

    override fun configure() {
        install(JobQueueEmptyMapBindingsModule)

        val configBinder = AmazonSqsQueueInstallerModule.configMapBinder(binder())
        configBinder.addBinding(config.jobClass).toInstance(config)
        AmazonSqsQueueInstallerModule.queueNameOwnersMapBinder(binder())
            .addBinding(config.queueName)
            .toInstance(config.jobClass)

        val jobsPendingPublishPreprocessorBinder =
            AmazonSqsQueueInstallerModule.jobsPendingPublishPreprocessorMapBinder(binder())
        for (preprocessorBinding in config.jobsPendingPublishPreprocessorBindings) {
            preprocessorBinding.invoke(jobsPendingPublishPreprocessorBinder.addBinding(config.jobClass), binder())
        }
    }
}
