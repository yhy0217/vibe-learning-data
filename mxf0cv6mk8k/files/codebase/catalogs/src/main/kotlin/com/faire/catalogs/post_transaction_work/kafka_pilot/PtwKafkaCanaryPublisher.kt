package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.post_transaction_work.PostTransactionWorkKey
import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueConfig
import com.faire.catalogs.post_transaction_work.PostTransactionWorkShardSpace
import com.faire.catalogs.post_transaction_work.proto.PtwKafkaCanary
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@Singleton
internal class PtwKafkaCanaryPublisher @Inject constructor(
    private val catalogsDatabase: CatalogsDatabase,
    private val clock: Clock,
    private val registeredQueues: Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>,
) {
    private val shardSpace = PostTransactionWorkShardSpace()

    fun publish(session: WriteSession, runId: UUID, sequence: Int): PostTransactionWorkKey {
        check(registeredQueues.none { it.queueName == QUEUE_NAME }) { "The PTW Kafka canary queue is registered" }
        require(sequence >= 1)
        val subject = "$runId:$sequence"
        val claimBucket = shardSpace.bucketForSubject(subject)
        val payload = PtwKafkaCanary(runId = runId.toString(), sequence = sequence).encode()
        val nextAttemptAt = OffsetDateTime.ofInstant(Instant.ofEpochMilli(clock.currentTimeMillis()), ZoneOffset.UTC)
        val workId = catalogsDatabase.ptwKafkaCanaryQueries.insertSucceededWork(
            claimBucket = claimBucket,
            queueName = QUEUE_NAME,
            subject = subject,
            origin = ORIGIN,
            payload = payload,
            nextAttemptAt = nextAttemptAt,
        ).executeAsOne()
        return PostTransactionWorkKey(claimBucket = claimBucket, queueName = QUEUE_NAME, workId = workId)
    }

    companion object {
        const val QUEUE_NAME = "ptw_kafka_shadow_canary_v1"
        private const val ORIGIN = "kafka_shadow_canary"
    }
}
