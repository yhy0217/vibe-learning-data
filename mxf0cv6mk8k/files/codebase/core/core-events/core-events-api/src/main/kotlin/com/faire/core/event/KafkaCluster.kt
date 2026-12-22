package com.faire.core.event

/**
 * Which Kafka cluster a stream's consumers and publishers should use.
 */
enum class KafkaCluster {
    /**
     * The dedicated low-latency S2S cluster. Used when an event has no [KafkaClusterTarget].
     */
    DEFAULT,

    /**
     * The cheaper high-volume cluster for analytics streams (production-analytics / staging-analytics).
     * Publishes are batched and acknowledged with 1-2s latency, and the producer is not idempotent, so retries can
     * duplicate or reorder records. Publish asynchronously and only events whose consumers tolerate that.
     */
    ANALYTICS,

    /**
     * The `core` Enterprise serverless cluster that S2S streams are moving to from [DEFAULT].
     * Consumers only for now; publishing to it is not supported yet.
     */
    CORE,
}

/**
 * Selects the Kafka cluster for an event stream. Annotate the **event** class (same place as
 * [EventStreamName]), not the consumer.
 *
 * When absent, consumers subscribe on and publishers send to [KafkaCluster.DEFAULT].
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
annotation class KafkaClusterTarget(
    val cluster: KafkaCluster,
)

object KafkaClusterResolver {
    fun resolve(eventClass: Class<out Event>): KafkaCluster =
        eventClass.getAnnotation(KafkaClusterTarget::class.java)?.cluster ?: KafkaCluster.DEFAULT
}
