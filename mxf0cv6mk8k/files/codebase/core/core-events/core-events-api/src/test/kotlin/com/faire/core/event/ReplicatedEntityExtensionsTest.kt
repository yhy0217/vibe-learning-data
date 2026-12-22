package com.faire.core.event

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class ReplicatedEntityExtensionsTest {
    @Test
    fun `verify isReplicated() returns true for replicated entity`() {
        assertThat(DbTestReplicatedEntity::class.isReplicatedButNotMigrating()).isTrue()
        assertThat(DbTestMigratingReplicatedEntity::class.isReplicatedButNotMigrating()).isFalse()
    }

    private class DbTestReplicatedEntity : DbReplicatedEntity<VersionedEntityEvent> {
        override val id: Id<DbTestReplicatedEntity>
            get() = TODO("Not yet implemented")

        override var sourceVersion: Long
            get() = TODO()
            set(value) {}

        override fun sync(event: VersionedEntityEvent) {
            TODO()
        }

        override fun initialize(session: WriteSession, event: VersionedEntityEvent) = Unit
    }

    private class DbTestMigratingReplicatedEntity : DbMigratingReplicatedEntity<VersionedEntityEvent> {
        override val id: Id<DbTestMigratingReplicatedEntity>
            get() = TODO("Not yet implemented")

        override var wasReplicated: Boolean = false

        override var sourceVersion: Long
            get() = TODO()
            set(value) {}

        override fun sync(event: VersionedEntityEvent) {
            TODO()
        }

        override fun initialize(session: WriteSession, event: VersionedEntityEvent) = Unit
    }
}
