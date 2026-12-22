package com.faire.catalogs.post_transaction_work

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.catalogs.TestDb
import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Published
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.proto.data.TestRequest
import com.squareup.wire.FieldEncoding
import com.squareup.wire.ProtoAdapter
import com.squareup.wire.ProtoReader
import com.squareup.wire.ProtoWriter
import faire.validation.TestMessageWithOwnedTokenValidationAnnotation
import faire.validation.TestMessageWithTokenFormatValidation
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import kotlin.reflect.KClass

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkPublisherTest {
    companion object {
        @JvmField
        @RegisterExtension
        val db = TestDb.create()

        private val config = PostTransactionWorkQueueConfig(
            queueName = "product_reindex",
            payloadAdapter = TestRequest.ADAPTER,
            handler = FakePostTransactionWorkHandler<TestRequest>(),
            owningProductArea = ProductArea.COCKROACH_DB,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 4) },
            priority = PostTransactionWorkPriority.LOW,
        )

        private val tokenConfig = PostTransactionWorkQueueConfig(
            queueName = "token_queue",
            payloadAdapter = TestMessageWithTokenFormatValidation.ADAPTER,
            handler = object : PostTransactionWorkHandler<TestMessageWithTokenFormatValidation> {
                override fun handle(payload: TestMessageWithTokenFormatValidation) = Unit
            },
            owningProductArea = ProductArea.COCKROACH_DB,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 4) },
        )
    }

    private val store = createPostTransactionWorkStore()
    private val clock = TestClock()
    private val payloadValidation = TestPostTransactionWorkPayloadValidation.create()
    private val publisher = createPostTransactionWorkPublisher(store, clock, config, payloadValidation)
    private val tokenPublisher = createPostTransactionWorkPublisher(store, clock, tokenConfig, payloadValidation)

    private val tester = PostTransactionWorkStoreTester(
        store = store,
        connectionScope = object : ConnectionScope {
            override fun <T> execute(block: (java.sql.Connection) -> T): T =
                db.withConnection(block)
        },
    )

    @Test
    fun `publishEntityWork inserts work with subject, origin and proto-encoded payload`() {
        val payload = TestRequest(testParameter = "reindex-product")

        val key = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_token_123",
                payload = payload,
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }

        tester.assertWork(key, "Published entity work should survive commit and be readable") {
            hasSubject("product_token_123")
            hasOrigin(TestPostTransactionWorkOrigin.TEST)
            hasPayloadProto(payload)
            hasState(PostTransactionWorkState.PENDING)
        }
    }

    @Test
    fun `publishWork inserts work without subject`() {
        val payload = TestRequest(testParameter = "maintenance-run")

        val key = db.inTransaction { session ->
            publisher.publishWork(
                session = session,
                payload = payload,
                origin = TestPostTransactionWorkOrigin.OTHER_TEST,
            )
        }

        tester.assertWork(key, "Published work should survive commit and be readable") {
            hasNoSubject()
            hasOrigin(TestPostTransactionWorkOrigin.OTHER_TEST)
            hasPayloadProto(payload)
            hasState(PostTransactionWorkState.PENDING)
        }
    }

    @Test
    fun `publishEntityWork assigns deterministic bucket from subject`() {
        val key1 = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_token_456",
                payload = TestRequest(testParameter = "first"),
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }
        val key2 = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_token_456",
                payload = TestRequest(testParameter = "second"),
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }

        assertThat(key1.claimBucket).isEqualTo(key2.claimBucket)
    }

    @Test
    fun `published work is claimable immediately after commit`() {
        val payload = TestRequest(testParameter = "claimable-work")

        val key = db.inTransaction { session ->
            publisher.publishEntityWork(
                session = session,
                subject = "product_token_456",
                payload = payload,
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }

        val claims = tester.claimDue(
            queueName = "product_reindex",
            claimBucket = key.claimBucket,
            now = PostTransactionWorkStoreTester.DEFAULT_NOW,
        )

        tester.assertReturnedClaimKeys(
            reason = "Published work should be claimable immediately after commit",
            actualClaims = claims,
            expectedKeys = listOf(key),
        )
        assertThat(claims.single().subject).isEqualTo("product_token_456")
        assertThat(claims.single().origin).isEqualTo(TestPostTransactionWorkOrigin.TEST.label)
    }

    @Test
    fun `published work is counted by origin once its transaction commits`() {
        db.inTransaction { session ->
            publisher.publishWork(
                session = session,
                payload = TestRequest(testParameter = "first"),
                origin = TestPostTransactionWorkOrigin.TEST,
            )
            publisher.publishEntityWork(
                session = session,
                subject = "product_token_789",
                payload = TestRequest(testParameter = "second"),
                origin = TestPostTransactionWorkOrigin.TEST,
            )
            publisher.publishEntityWork(
                session = session,
                subject = "product_token_790",
                payload = TestRequest(testParameter = "third"),
                origin = TestPostTransactionWorkOrigin.OTHER_TEST,
            )
        }

        assertThatMetric(Published)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                Published.Labels.QUEUE_NAME withValue config.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.LOW,
                Published.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
            )
            .hasCountOf(2)
        assertThatMetric(Published)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                Published.Labels.QUEUE_NAME withValue config.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.LOW,
                Published.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.OTHER_TEST.label,
            )
            .hasCountOf(1)
    }

    @Test
    fun `publish with well-formed tokens commits the work`() {
        val productToken = Token.generate<PRODUCT>().id
        val payload = TestMessageWithTokenFormatValidation(
            brandToken = Token.generate<BRAND>().id,
            productToken = productToken,
            orderTokens = listOf(Token.generate<ORDER>().id),
        )

        val key = db.inTransaction { session ->
            tokenPublisher.publishEntityWork(
                session = session,
                subject = productToken,
                payload = payload,
                origin = TestPostTransactionWorkOrigin.TEST,
            )
        }

        tester.assertWork(key, "Work with well-formed tokens should be written") {
            hasPayloadProto(payload)
            hasState(PostTransactionWorkState.PENDING)
        }
    }

    @Test
    fun `publish with a malformed token fails the caller's transaction before writing work`() {
        lateinit var validKey: PostTransactionWorkKey

        val exception = assertThrows<IllegalArgumentException> {
            db.inTransaction { session ->
                validKey = tokenPublisher.publishWork(
                    session = session,
                    payload = TestMessageWithTokenFormatValidation(brandToken = Token.generate<BRAND>().id),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
                tokenPublisher.publishWork(
                    session = session,
                    payload = TestMessageWithTokenFormatValidation(
                        brandToken = Token.generate<BRAND>().id,
                        orderTokens = listOf("o_1"),
                    ),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
            }
        }

        assertThat(exception).hasMessage(
            "TestMessageWithTokenFormatValidation failed validation: [InvalidFormat(field=orderTokens[0], " +
                "format=validation.token.invalid_format, formatArgs=[ORDER])]",
        )
        assertThat(tester.get(validKey)).isNull()
        assertThatMetric(Published)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                Published.Labels.QUEUE_NAME withValue tokenConfig.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue tokenConfig.priority,
                Published.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `work published in a rolled-back transaction is not counted`() {
        assertThrows<IllegalStateException> {
            db.inTransaction { session ->
                publisher.publishWork(
                    session = session,
                    payload = TestRequest(testParameter = "rolled-back"),
                    origin = TestPostTransactionWorkOrigin.TEST,
                )
                error("simulated failure after publishing")
            }
        }

        assertThatMetric(Published)
            .withLabelsFrom(ProductArea.COCKROACH_DB)
            .withLabels(
                Published.Labels.QUEUE_NAME withValue config.queueName,
                PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue PostTransactionWorkPriority.LOW,
                Published.Labels.ORIGIN withValue TestPostTransactionWorkOrigin.TEST.label,
            )
            .recordedNoMetrics()
    }

    @Test
    fun `creating a publisher fails for an adapter without a message type`() {
        val untypedAdapter = object : ProtoAdapter<TestRequest>(FieldEncoding.LENGTH_DELIMITED, null as KClass<*>?) {
            override fun encodedSize(value: TestRequest): Int {
                return TestRequest.ADAPTER.encodedSize(value)
            }

            override fun encode(writer: ProtoWriter, value: TestRequest) {
                TestRequest.ADAPTER.encode(writer, value)
            }

            override fun decode(reader: ProtoReader): TestRequest {
                return TestRequest.ADAPTER.decode(reader)
            }

            override fun redact(value: TestRequest): TestRequest {
                return value
            }
        }

        assertThatThrownBy {
            createPostTransactionWorkPublisher(
                store,
                clock,
                config.copy(payloadAdapter = untypedAdapter),
                payloadValidation,
            )
        }.isIllegalStateException(
            "product_reindex payload adapter has no message type; Wire message adapters always declare one",
        )
    }

    @Test
    fun `creating a publisher rejects a payload with an ownedToken rule`() {
        val ownedTokenConfig = PostTransactionWorkQueueConfig(
            queueName = "owned_token_queue",
            payloadAdapter = TestMessageWithOwnedTokenValidationAnnotation.ADAPTER,
            handler = object : PostTransactionWorkHandler<TestMessageWithOwnedTokenValidationAnnotation> {
                override fun handle(payload: TestMessageWithOwnedTokenValidationAnnotation) = Unit
            },
            owningProductArea = ProductArea.COCKROACH_DB,
            dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 4) },
        )

        assertThatThrownBy {
            createPostTransactionWorkPublisher(store, clock, ownedTokenConfig, payloadValidation)
        }.isIllegalArgumentException(
            "TestMessageWithOwnedTokenValidationAnnotation.productToken has an ownedToken rule, which needs a " +
                "request session; post-transaction work payloads must carry plain tokens",
        )
    }
}
