package com.faire.core.jobqueue

import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.CreationException
import com.google.inject.Guice
import com.google.inject.Key
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val QUEUE_NAME = "shared-queue"

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsQueueInstallerModuleTest {
    private class FirstJob : MqJob

    private class SecondJob : MqJob

    @TagProductArea(ProductArea.JOBS)
    private class SharedHandler : JobHandler<MqJob> {
        override fun handle(job: MqJob): JobRun = JobRun.done()
    }

    @TagProductArea(ProductArea.JOBS)
    private class FirstJobHandler : JobHandler<FirstJob> {
        override fun handle(job: FirstJob): JobRun = JobRun.done()
    }

    @TagProductArea(ProductArea.JOBS)
    private class SecondJobHandler : JobHandler<SecondJob> {
        override fun handle(job: SecondJob): JobRun = JobRun.done()
    }

    @Test
    fun `installing an identical queue twice registers it once`() {
        val injector = Guice.createInjector(
            firstJobQueue<SharedHandler>(),
            firstJobQueue<SharedHandler>(),
        )

        val configs = injector.getInstance(Key.get(typeLiteral<Map<Class<out MqJob>, AmazonSqsQueueConfig<*>>>()))
        assertThat(configs.keys).containsExactly(FirstJob::class.java)
    }

    @Test
    fun `two job classes sharing a queue name and handler fail injector creation`() {
        assertThatThrownBy {
            Guice.createInjector(
                firstJobQueue<SharedHandler>(),
                AmazonSqsQueueConfig.builder<SecondJob>()
                    .queueName(QUEUE_NAME)
                    .handlerClass<SharedHandler>()
                    .buildModule(),
            )
        }
            .isInstanceOf(CreationException::class.java)
            .hasMessageContaining(QUEUE_NAME)
    }

    @Test
    fun `two job classes sharing a queue name with different handlers fail injector creation`() {
        assertThatThrownBy {
            Guice.createInjector(
                firstJobQueue<FirstJobHandler>(),
                AmazonSqsQueueConfig.builder<SecondJob>()
                    .queueName(QUEUE_NAME)
                    .handlerClass<SecondJobHandler>()
                    .buildModule(),
            )
        }
            .isInstanceOf(CreationException::class.java)
            .hasMessageContaining(QUEUE_NAME)
    }

    private inline fun <reified H : JobHandler<FirstJob>> firstJobQueue() =
        AmazonSqsQueueConfig.builder<FirstJob>()
            .queueName(QUEUE_NAME)
            .handlerClass<H>()
            .buildModule()
}
