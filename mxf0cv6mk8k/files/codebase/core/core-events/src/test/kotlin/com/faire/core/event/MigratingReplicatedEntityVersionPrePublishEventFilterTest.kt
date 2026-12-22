package com.faire.core.event

import com.faire.api.isIllegalStateException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class MigratingReplicatedEntityVersionPrePublishEventFilterTest {
    private val filter = MigratingReplicatedEntityVersionPrePublishEventFilter()

    @Test
    fun `throw error if version lt sourceVersion when publishing replicated entity`() {
        val entity = DbTestMigratingPublishableEntity()
        entity.id = Id.of(1)
        entity.version = 1
        entity.sourceVersion = 2

        assertThatThrownBy {
            filter.allowPublish(entity)
        }.isIllegalStateException()
            .hasMessageContaining(
                "Cannot publish DbTestMigratingPublishableEntity with id: ${entity.id}." +
                    " Version: 1 is less than sourceVersion: 2",
            )
    }

    @Test
    fun `allow publish if version eq to sourceVersion when publishing replicated entity`() {
        val entity = DbTestMigratingPublishableEntity()
        entity.version = 2
        entity.sourceVersion = 2

        assertThat(filter.allowPublish(entity)).isTrue()
    }

    @Test
    fun `allow publish if version gt sourceVersion when publishing replicated entity`() {
        val entity = DbTestMigratingPublishableEntity()
        entity.version = 3
        entity.sourceVersion = 2

        assertThat(filter.allowPublish(entity)).isTrue()
    }
}
