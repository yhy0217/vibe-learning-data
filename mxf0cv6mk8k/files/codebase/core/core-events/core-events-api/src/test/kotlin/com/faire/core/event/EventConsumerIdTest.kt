package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class EventConsumerIdTest {

    @Test
    fun `valid kebab-case IDs construct successfully`() {
        assertThat(EventConsumerId.of("brand-refresh").value).isEqualTo("brand-refresh")
        assertThat(EventConsumerId.of("foo").value).isEqualTo("foo")
        assertThat(EventConsumerId.of("a1b2").value).isEqualTo("a1b2")
    }

    @Test
    fun `uppercase characters throw IllegalArgumentException`() {
        assertThatThrownBy { EventConsumerId.of("BrandRefresh") }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("must be kebab-case")
    }

    @Test
    fun `underscores throw IllegalArgumentException`() {
        assertThatThrownBy { EventConsumerId.of("brand_refresh") }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("must be kebab-case")
    }

    @Test
    fun `31-char IDs throw IllegalArgumentException`() {
        val id = "a".repeat(31)
        assertThatThrownBy { EventConsumerId.of(id) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("max ${EventConsumerId.MAX_LENGTH}")
    }

    @Test
    fun `30-char IDs succeed`() {
        val id = "a".repeat(30)
        assertThat(EventConsumerId.of(id).value).isEqualTo(id)
    }

    @Test
    fun `derive strips EventConsumer suffix and kebab-cases`() {
        assertThat(EventConsumerId.derive(BrandRefreshEventConsumer::class.java))
            .isEqualTo(EventConsumerId.of("brand-refresh"))
    }

    @Test
    fun `derive strips Consumer suffix and kebab-cases`() {
        assertThat(EventConsumerId.derive(BarConsumer::class.java))
            .isEqualTo(EventConsumerId.of("bar"))
    }

    @Test
    fun `derive kebab-cases class name when no recognized suffix`() {
        assertThat(EventConsumerId.derive(BrandPoller::class.java))
            .isEqualTo(EventConsumerId.of("brand-poller"))
    }

    @Test
    fun `derive returns null when derived name exceeds MAX_LENGTH`() {
        assertThat(EventConsumerId.derive(TooLongNameForAConsumerClassEventConsumer::class.java))
            .isNull()
    }

    @Test
    fun `deriveFromEntityType strips Db prefix and appends -repl`() {
        assertThat(EventConsumerId.deriveFromEntityType("DbTestBrand"))
            .isEqualTo(EventConsumerId.of("test-brand-repl"))
    }

    @Test
    fun `deriveFromEntityType works without Db prefix`() {
        assertThat(EventConsumerId.deriveFromEntityType("Order"))
            .isEqualTo(EventConsumerId.of("order-repl"))
    }

    @Test
    fun `deriveFromEntityType returns null when derived name exceeds MAX_LENGTH`() {
        assertThat(EventConsumerId.deriveFromEntityType("DbVeryLongEntityNameThatWillExceedTheLimit"))
            .isNull()
    }

    @Test
    fun `toString returns the raw value`() {
        assertThat(EventConsumerId.of("brand-refresh").toString()).isEqualTo("brand-refresh")
    }

    private class BrandRefreshEventConsumer
    private class BarConsumer
    private class BrandPoller
    private class TooLongNameForAConsumerClassEventConsumer
}
