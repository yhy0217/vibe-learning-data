package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.api.isIllegalStateException
import com.faire.catalogs.CatalogsDatabaseModule
import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.catalogs.post_transaction_work.ConnectionScope
import com.faire.catalogs.post_transaction_work.FakePostTransactionWorkHandler
import com.faire.catalogs.post_transaction_work.PostTransactionWorkDynamicConfig
import com.faire.catalogs.post_transaction_work.PostTransactionWorkPriority
import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueConfig
import com.faire.catalogs.post_transaction_work.PostTransactionWorkState
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStoreTester
import com.faire.catalogs.post_transaction_work.TestPostTransactionWorkOrigin
import com.faire.catalogs.post_transaction_work.TestPostTransactionWorkPayloadValidation
import com.faire.catalogs.post_transaction_work.createPostTransactionWorkPublisher
import com.faire.catalogs.post_transaction_work.createPostTransactionWorkStore
import com.faire.catalogs.post_transaction_work.proto.PtwKafkaCanary
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.proto.data.TestRequest
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.util.UUID

private object PtwKafkaCanaryTestModule : KAbstractModule() {
    override fun configure() {
        install(
            BaseFaireMiskTestModule(
                serviceName = "catalogs",
                webConfig = WebConfig(port = 0),
                installSettings = true,
                installNoopStringTranslator = true,
            ),
        )
        install(TestCockroachDbModule("catalogs"))
        install(CatalogsDatabaseModule)
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class PtwKafkaCanaryTest {
    @MiskTestModule
    private val module = PtwKafkaCanaryTestModule

    @Inject
    private lateinit var catalogsDatabase: CatalogsDatabase

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    private val store = createPostTransactionWorkStore()
    private val payloadValidation = TestPostTransactionWorkPayloadValidation.create()
    private val controlQueue = PostTransactionWorkQueueConfig(
        queueName = "product_reindex",
        payloadAdapter = TestRequest.ADAPTER,
        handler = FakePostTransactionWorkHandler<TestRequest>(),
        owningProductArea = ProductArea.COCKROACH_DB,
        dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 4) },
        priority = PostTransactionWorkPriority.LOW,
    )

    @Test
    fun `publishes canary rows directly in succeeded state without interfering with other queues`() {
        val canaryPublisher = PtwKafkaCanaryPublisher(catalogsDatabase, clock, setOf(controlQueue))
        val controlPublisher = createPostTransactionWorkPublisher(store, clock, controlQueue, payloadValidation)
        val tester = PostTransactionWorkStoreTester(
            store,
            object : ConnectionScope {
                override fun <T> execute(block: (Connection) -> T): T {
                    return transactor.callPrimary { session -> session.doWork { block(it) } }
                }
            },
        )
        val runId = UUID.randomUUID()
        val marker = "$runId:1"
        val (canaryKey, controlKey) = transactor.callPrimary { session ->
            val canary = canaryPublisher.publish(session, runId, 1)
            val control = controlPublisher.publishEntityWork(
                session,
                marker,
                TestRequest(testParameter = marker),
                TestPostTransactionWorkOrigin.TEST,
            )
            canary to control
        }

        assertThat(canaryKey.queueName).isEqualTo(PtwKafkaCanaryPublisher.QUEUE_NAME)
        assertThat(canaryKey.claimBucket).isEqualTo(controlKey.claimBucket)
        val claims = tester.claimDue(queueName = controlQueue.queueName, claimBucket = controlKey.claimBucket)
        tester.assertReturnedClaimKeys(
            reason = "The existing queue must claim only its own work",
            actualClaims = claims,
            expectedKeys = listOf(controlKey),
        )
        tester.assertWork(canaryKey, "The canary row should be persisted directly in succeeded state with its payload") {
            hasSubject(marker)
            hasPayloadProto(PtwKafkaCanary(runId = runId.toString(), sequence = 1))
            hasState(PostTransactionWorkState.SUCCEEDED)
        }
    }

    @Test
    fun `refuses to publish when the canary queue is registered`() {
        val registeredCanaryQueue = PostTransactionWorkQueueConfig(
            queueName = PtwKafkaCanaryPublisher.QUEUE_NAME,
            payloadAdapter = PtwKafkaCanary.ADAPTER,
            handler = FakePostTransactionWorkHandler<PtwKafkaCanary>(),
            owningProductArea = ProductArea.COCKROACH_DB,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 1) },
            priority = PostTransactionWorkPriority.LOW,
        )
        val misconfiguredPublisher = PtwKafkaCanaryPublisher(
            catalogsDatabase,
            clock,
            setOf(controlQueue, registeredCanaryQueue),
        )

        assertThatThrownBy {
            transactor.callPrimary { misconfiguredPublisher.publish(it, UUID.randomUUID(), 1) }
        }
            .isIllegalStateException()
            .hasMessage("The PTW Kafka canary queue is registered")
    }
}
