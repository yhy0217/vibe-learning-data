package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.User
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class BaseEventConsumerModuleTest {

    @Test
    fun `fails when json consumer event stream name starts with proto`() {
        assertThatThrownBy {
            SingleEventConsumerModule.create<ProtoPrefixedJsonConsumer>()
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("must not start with 'proto_'")
    }

    @Test
    fun `fails when proto event consumer event stream name starts with proto (double prefix)`() {
        assertThatThrownBy {
            SingleEventConsumerModule.create<ProtoDoublePrefixConsumer>()
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("must not start with 'proto_'")
    }

    @Test
    fun `passes for proto event consumer with clean stream name`() {
        assertThatCode {
            SingleEventConsumerModule.create<ValidProtoConsumer>()
        }.doesNotThrowAnyException()
    }

    @Test
    fun `KafkaClusterTarget annotates analytics streams`() {
        assertThat(
            AnalyticsClusterEvent::class.java.getAnnotation(KafkaClusterTarget::class.java)?.cluster,
        ).isEqualTo(KafkaCluster.ANALYTICS)
        assertThat(
            ValidProtoEvent::class.java.getAnnotation(KafkaClusterTarget::class.java),
        ).isNull()
        assertThatCode {
            SingleEventConsumerModule.create<AnalyticsClusterConsumer>()
        }.doesNotThrowAnyException()
    }

    @EventStreamName("proto_bad-events")
    private data class ProtoPrefixedJsonEvent(val message: String) : Event {
        override fun shardingKey(): String = message
    }

    @TagProductArea(ProductArea.TEST)
    private class ProtoPrefixedJsonConsumer : SingleEventConsumer<ProtoPrefixedJsonEvent> {
        override fun consume(event: ProtoPrefixedJsonEvent) = Unit
    }

    @EventStreamName("proto_bad-events")
    private data class ProtoDoublePrefixEvent(
        override val proto: User,
    ) : ProtoEvent<User> {
        override fun shardingKey(): String = checkNotNull(proto.name)
    }

    @TagProductArea(ProductArea.TEST)
    private class ProtoDoublePrefixConsumer : SingleEventConsumer<ProtoDoublePrefixEvent> {
        override fun consume(event: ProtoDoublePrefixEvent) = Unit
    }

    @EventStreamName("good-events")
    private data class ValidProtoEvent(
        override val proto: User,
    ) : ProtoEvent<User> {
        override fun shardingKey(): String = checkNotNull(proto.name)
    }

    @TagProductArea(ProductArea.TEST)
    private class ValidProtoConsumer : SingleEventConsumer<ValidProtoEvent> {
        override fun consume(event: ValidProtoEvent) = Unit
    }

    @EventStreamName("analytics-events")
    @KafkaClusterTarget(KafkaCluster.ANALYTICS)
    private data class AnalyticsClusterEvent(
        override val proto: User,
    ) : ProtoEvent<User> {
        override fun shardingKey(): String = checkNotNull(proto.name)
    }

    @TagProductArea(ProductArea.TEST)
    private class AnalyticsClusterConsumer : SingleEventConsumer<AnalyticsClusterEvent> {
        override fun consume(event: AnalyticsClusterEvent) = Unit
    }
}
