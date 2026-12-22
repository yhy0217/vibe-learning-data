package com.faire.catalogs.post_transaction_work

import com.faire.common.test.ResettableFake
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.core.time.TestClock
import com.faire.persistence.WriteSession
import com.faire.proto.data.TestRequest
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import com.google.inject.Guice
import com.google.inject.Injector
import com.google.inject.Key
import com.google.inject.TypeLiteral
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val QUEUE_NAME = "test_queue"
private const val CLAIM_LEASES = 3

@TagProductArea(ProductArea.COCKROACH_DB)
private object TestQueue : PostTransactionWorkQueueDefinition<TestRequest> by
PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
    queueName = QUEUE_NAME,
    shardSpace = PostTransactionWorkShardSpace(claimBuckets = 8),
    dynamicConfig = { PostTransactionWorkDynamicConfig(claimLeases = CLAIM_LEASES) },
)

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkQueueModuleTest {
    private val settings = FakeSettings.create()
    private val handled = mutableListOf<TestRequest>()
    private val handler = FakePostTransactionWorkHandler<TestRequest> { handled += it }

    private val injector: Injector = Guice.createInjector(
        object : KAbstractModule() {
            override fun configure() {
                bind<Settings>().toInstance(settings)
                bindTypeLiteral<FakePostTransactionWorkHandler<TestRequest>>().toInstance(handler)
                bind<Clock>().toInstance(TestClock())
                bind<PostTransactionWorkStore>().toInstance(FakePostTransactionWorkStore())
                bind<PostTransactionWorkPayloadValidation>().toInstance(
                    TestPostTransactionWorkPayloadValidation.create(),
                )
            }
        },
        PostTransactionWorkQueueModule(TestQueue),
    )

    @Test
    fun `worker and publisher share one config singleton built from the bound handler`() {
        val config = injector.getInstance(TestQueue.configKey)
        val registered = injector.getInstance(
            Key.get(object : TypeLiteral<Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>>() {}),
        )

        assertThat(registered).containsExactly(config)
        assertThat(injector.getInstance(TestQueue.configKey)).isSameAs(config)
        with(config) {
            assertThat(queueName).isEqualTo(QUEUE_NAME)
            assertThat(owningProductArea).isEqualTo(ProductArea.COCKROACH_DB)
            assertThat(payloadAdapter).isEqualTo(TestRequest.ADAPTER)
            assertThat(handler).isSameAs(this@PostTransactionWorkQueueModuleTest.handler)
            assertThat(dynamicConfigProvider().claimLeases).isEqualTo(CLAIM_LEASES)
        }
        assertThat(injector.getInstance(TestQueue.publisherKey))
            .isInstanceOf(RealPostTransactionWorkPublisher::class.java)
            .isSameAs(injector.getInstance(TestQueue.publisherKey))
    }

    @Test
    fun `dispatching test binding runs the bound handler on commit without registering a worker queue`() {
        val testInjector = Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    bind<Settings>().toInstance(settings)
                    bindTypeLiteral<FakePostTransactionWorkHandler<TestRequest>>().toInstance(handler)
                }
            },
            TestPostTransactionWorkQueueModule.dispatchingOnCommit(TestQueue),
        )

        val publisher = testInjector.getInstance(TestQueue.publisherKey)
        val session = mockk<WriteSession> {
            every { addPostCommitTask(any<Runnable>()) } answers { firstArg<Runnable>().run() }
        }
        val payload = TestRequest(testParameter = "dispatched")

        publisher.publishWork(session = session, payload = payload, origin = TestPostTransactionWorkOrigin.TEST)

        assertThat(handled).containsExactly(payload)
        assertThat(publisher)
            .isInstanceOf(FakeCommitDispatchingPostTransactionWorkPublisher::class.java)
            .isSameAs(testInjector.getInstance(TestQueue.publisherKey))
        assertThat(
            testInjector.getExistingBinding(
                Key.get(object : TypeLiteral<Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>>() {}),
            ),
        ).isNull()
    }

    @Test
    fun `installing the same queue module twice registers the queue once`() {
        val testInjector = Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    bind<Settings>().toInstance(settings)
                    bindTypeLiteral<FakePostTransactionWorkHandler<TestRequest>>().toInstance(handler)
                    bind<Clock>().toInstance(TestClock())
                    bind<PostTransactionWorkStore>().toInstance(FakePostTransactionWorkStore())
                    bind<PostTransactionWorkPayloadValidation>()
                        .toInstance(TestPostTransactionWorkPayloadValidation.create())
                }
            },
            PostTransactionWorkQueueModule(TestQueue),
            PostTransactionWorkQueueModule(TestQueue),
        )

        assertThat(
            testInjector.getInstance(
                Key.get(object : TypeLiteral<Set<@JvmSuppressWildcards PostTransactionWorkQueueConfig<*>>>() {}),
            ),
        ).containsExactly(testInjector.getInstance(TestQueue.configKey))
    }

    @Test
    fun `installing the same dispatching test binding twice binds the publisher once`() {
        val testInjector = Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    bind<Settings>().toInstance(settings)
                    bindTypeLiteral<FakePostTransactionWorkHandler<TestRequest>>().toInstance(handler)
                }
            },
            TestPostTransactionWorkQueueModule.dispatchingOnCommit(TestQueue),
            TestPostTransactionWorkQueueModule.dispatchingOnCommit(TestQueue),
        )

        assertThat(testInjector.getInstance(TestQueue.publisherKey))
            .isInstanceOf(FakeCommitDispatchingPostTransactionWorkPublisher::class.java)
    }

    @Test
    fun `installing the same recording test binding twice binds one resettable fake`() {
        val testInjector = Guice.createInjector(
            TestPostTransactionWorkQueueModule.recording(TestQueue),
            TestPostTransactionWorkQueueModule.recording(TestQueue),
        )

        val fake = testInjector.getInstance(
            Key.get(object : TypeLiteral<FakePostTransactionWorkPublisher<TestRequest>>() {}),
        )
        assertThat(testInjector.getInstance(TestQueue.publisherKey)).isSameAs(fake)
        assertThat(
            testInjector.getInstance(Key.get(object : TypeLiteral<Set<@JvmSuppressWildcards ResettableFake>>() {})),
        ).containsExactly(fake)
    }
}
