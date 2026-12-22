package com.faire.catalogs.post_transaction_work

import com.faire.api.isIllegalArgumentException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TestRequest
import com.faire.settings.Settings
import com.faire.settings.definitions.TypedFeatureSetting
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val QUEUE_NAME = "test_queue"

@TagProductArea(ProductArea.COCKROACH_DB)
private object OwnedTestQueue : PostTransactionWorkQueueDefinition<TestRequest> by
PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
    queueName = QUEUE_NAME,
    dynamicConfig = { PostTransactionWorkDynamicConfig(claimLeases = 1) },
)

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkQueueDefinitionTest {
    private val claimLeasesSetting = mockk<TypedFeatureSetting<Int, Unit>>()
    private val handlerConcurrencySetting = mockk<TypedFeatureSetting<Int, Unit>>()
    private val settings = mockk<Settings> {
        every { get(claimLeasesSetting) } returns 4
        every { get(handlerConcurrencySetting) } returns 6
    }

    @Test
    fun `setting overload reads the lease count and handler concurrency from their settings`() {
        val definition =
            PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
                queueName = QUEUE_NAME,
                claimLeasesSetting = claimLeasesSetting,
                handlerConcurrencySetting = handlerConcurrencySetting,
            )

        assertThat(definition.config().dynamicConfigProvider())
            .isEqualTo(PostTransactionWorkDynamicConfig(claimLeases = 4, maxHandlerConcurrency = 6))
    }

    @Test
    fun `setting overload runs handlers serially without a concurrency setting`() {
        val definition =
            PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
                queueName = QUEUE_NAME,
                claimLeasesSetting = claimLeasesSetting,
            )

        assertThat(definition.config().dynamicConfigProvider())
            .isEqualTo(PostTransactionWorkDynamicConfig(claimLeases = 4, maxHandlerConcurrency = 1))
    }

    @Test
    fun `config re-reads the settings on every dynamic config read`() {
        val definition =
            PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
                queueName = QUEUE_NAME,
                claimLeasesSetting = claimLeasesSetting,
            )
        val config = definition.config()

        every { settings.get(claimLeasesSetting) } returns 9

        assertThat(config.dynamicConfigProvider().claimLeases).isEqualTo(9)
    }

    @Test
    fun `queues default to the default priority`() {
        val definition =
            PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
                queueName = QUEUE_NAME,
                claimLeasesSetting = claimLeasesSetting,
            )

        assertThat(definition.config().priority)
            .isEqualTo(PostTransactionWorkPriority.DEFAULT)
    }

    @Test
    fun `setting overload forwards a custom priority to the config`() {
        val definition =
            PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
                queueName = QUEUE_NAME,
                claimLeasesSetting = claimLeasesSetting,
                priority = PostTransactionWorkPriority.CRITICAL,
            )

        assertThat(definition.config().priority)
            .isEqualTo(PostTransactionWorkPriority.CRITICAL)
    }

    @Test
    fun `dynamic config overload forwards a custom priority to the config`() {
        val definition =
            PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
                queueName = QUEUE_NAME,
                priority = PostTransactionWorkPriority.LOW,
            ) { PostTransactionWorkDynamicConfig(claimLeases = 1) }

        assertThat(definition.config().priority)
            .isEqualTo(PostTransactionWorkPriority.LOW)
    }

    @Test
    fun `owner comes from the TagProductArea on the definition object`() {
        assertThat(OwnedTestQueue.toConfig(FakePostTransactionWorkHandler(), settings).owningProductArea)
            .isEqualTo(ProductArea.COCKROACH_DB)
    }

    @Test
    fun `definition without TagProductArea is rejected`() {
        val definition =
            PostTransactionWorkQueueDefinition.create<TestRequest, FakePostTransactionWorkHandler<TestRequest>>(
                queueName = QUEUE_NAME,
                claimLeasesSetting = claimLeasesSetting,
            )

        assertThatThrownBy { definition.toConfig(FakePostTransactionWorkHandler(), settings) }
            .isIllegalArgumentException(
                "Queue '$QUEUE_NAME' has no owner: annotate ${definition.javaClass.name} with @TagProductArea",
            )
    }

    private fun PostTransactionWorkQueueDefinition<TestRequest>.config(): PostTransactionWorkQueueConfig<TestRequest> =
        toConfig(FakePostTransactionWorkHandler(), settings, ProductArea.COCKROACH_DB)
}
