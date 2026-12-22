package com.faire.core.event

import com.faire.core.event.ReplicatedEntityEventConsumer.Companion.hasPendingTranslations
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.Translation
import com.faire.localization.Translation.State.PENDING
import com.faire.localization.Translation.State.TRANSLATED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class ReplicatedEntityEventConsumerTest {
    @Test
    fun `translation statuses on an event can be checked`() {
        val eventWithPendingTranslation = TestEvent(
            version = 0,
            nameTranslation = Translation("Name", PENDING),
            descriptionTranslation = null,
        )
        assertThat(eventWithPendingTranslation.hasPendingTranslations()).isTrue()

        val eventWithTranslatedTranslation = TestEvent(
            version = 0,
            nameTranslation = Translation("Name", TRANSLATED),
            descriptionTranslation = null,
        )
        assertThat(eventWithTranslatedTranslation.hasPendingTranslations()).isFalse()

        val eventWithMixedTranslationStatuses = TestEvent(
            version = 0,
            nameTranslation = Translation("Name", TRANSLATED),
            descriptionTranslation = Translation("Description", PENDING),
        )
        assertThat(eventWithMixedTranslationStatuses.hasPendingTranslations()).isTrue()
    }

    // This cannot be private as we need to access its fields using reflection.
    internal data class TestEvent(
        override val version: Long,
        val nameTranslation: Translation,
        val descriptionTranslation: Translation?,
    ) : VersionedEntityEvent {
        override fun shardingKey(): String {
            return "sharding-key"
        }
    }
}
