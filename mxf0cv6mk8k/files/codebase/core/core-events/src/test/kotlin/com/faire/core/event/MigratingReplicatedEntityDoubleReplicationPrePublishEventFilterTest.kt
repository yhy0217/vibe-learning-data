package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class MigratingReplicatedEntityDoubleReplicationPrePublishEventFilterTest {
    private val filter = MigratingReplicatedEntityDoubleReplicationPrePublishEventFilter()

    @Test
    fun `skip publishing iff change is due to replication, ie wasReplicated = true`() {
        val entity = DbTestMigratingPublishableEntity()

        entity.wasReplicated = true
        assertThat(filter.allowPublish(entity)).isFalse()
    }

    @Test
    fun `allow publishing if change is not due to replication, ie wasReplicated = false`() {
        val entity = DbTestMigratingPublishableEntity()

        entity.wasReplicated = false
        assertThat(filter.allowPublish(entity)).isTrue()
    }

    @Test
    fun `non-DbMigratingReplicatedEntity returns true`() {
        val entity = DbTestPublishableEntity()
        assertThat(filter.allowPublish(entity)).isTrue()
    }
}
