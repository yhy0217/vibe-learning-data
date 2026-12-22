package com.faire.core.event

import com.faire.core.env.FakeAwsRegions
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class EventStreamNameTest {

    @Test
    fun `inter-service event produces unchanged stream name`() {
        assertThat(eventStreamName(InterServiceTestEvent::class.java))
            .isEqualTo(StreamName("my-events"))
    }

    @Test
    fun `inter-service event ignores serviceName and awsRegion when provided`() {
        assertThat(
            eventStreamName(
                InterServiceTestEvent::class.java,
                serviceName = ServiceName("my-service"),
                awsRegion = FakeAwsRegions.create(),
            ),
        ).isEqualTo(StreamName("my-events"))
    }

    @Test
    fun `global intra-service event produces prefixed stream name`() {
        assertThat(
            eventStreamName(
                GlobalIntraServiceTestEvent::class.java,
                serviceName = ServiceName("my-service"),
            ),
        ).isEqualTo(StreamName("my-service-global-my-events"))
    }

    @Test
    fun `regional intra-service event produces prefixed stream name with region`() {
        assertThat(
            eventStreamName(
                RegionalIntraServiceTestEvent::class.java,
                serviceName = ServiceName("my-service"),
                awsRegion = FakeAwsRegions.create(region = "us-east-1"),
            ),
        ).isEqualTo(StreamName("my-service-us-east-1-my-events"))
    }

    @Test
    fun `global intra-service event without serviceName throws`() {
        assertThatThrownBy {
            eventStreamName(GlobalIntraServiceTestEvent::class.java)
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("@IntraServiceEvent")
            .hasMessageContaining("serviceName")
    }

    @Test
    fun `regional intra-service event without serviceName throws`() {
        assertThatThrownBy {
            eventStreamName(RegionalIntraServiceTestEvent::class.java)
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("@IntraServiceEvent")
            .hasMessageContaining("serviceName")
    }

    @Test
    fun `regional intra-service event without awsRegion throws`() {
        assertThatThrownBy {
            eventStreamName(
                RegionalIntraServiceTestEvent::class.java,
                serviceName = ServiceName("my-service"),
            )
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("REGIONAL")
            .hasMessageContaining("awsRegion")
    }

    @Test
    fun `event without EventStreamName annotation throws`() {
        assertThatThrownBy {
            eventStreamName(UnannotatedTestEvent::class.java)
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("@EventStreamName")
    }

    @EventStreamName("my-events")
    private data class InterServiceTestEvent(val id: String) : Event {
        override fun shardingKey(): String = id
    }

    @EventStreamName("my-events")
    @IntraServiceEvent(IntraServiceEventScope.GLOBAL)
    private data class GlobalIntraServiceTestEvent(val id: String) : Event {
        override fun shardingKey(): String = id
    }

    @EventStreamName("my-events")
    @IntraServiceEvent(IntraServiceEventScope.REGIONAL)
    private data class RegionalIntraServiceTestEvent(val id: String) : Event {
        override fun shardingKey(): String = id
    }

    private data class UnannotatedTestEvent(val id: String) : Event {
        override fun shardingKey(): String = id
    }
}
