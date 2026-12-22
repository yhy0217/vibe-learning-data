package com.faire.layout

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.ConsumerCount
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.search.SearchMissionEmailCandidateJob
import com.faire.layout.search.SearchMissionEmailCandidateJobHandler
import com.google.inject.spi.Elements
import com.google.inject.spi.InstanceBinding
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class LayoutTasksModuleTest {
    @Test
    fun `search mission email candidate queue caps consumers across the service group`() {
        val config = Elements.getElements(LayoutTasksModule)
            .asSequence()
            .filterIsInstance<InstanceBinding<*>>()
            .mapNotNull { it.instance as? AmazonSqsQueueConfig<*> }
            .single { it.jobClass == SearchMissionEmailCandidateJob::class.java }

        assertThat(config.handlerClass).isEqualTo(SearchMissionEmailCandidateJobHandler::class.java)
        assertThat(config.consumerCount).isEqualTo(ConsumerCount.PerServiceGroup(5))
    }
}
