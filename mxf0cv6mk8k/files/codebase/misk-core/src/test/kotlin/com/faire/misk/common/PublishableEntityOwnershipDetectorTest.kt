package com.faire.misk.common

import com.faire.core.event.Event
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CustomTransactorId
import com.faire.persistence.DbEntity
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class PublishableEntityOwnershipDetectorTest {
    @Test
    fun `no failures when a custom-only PublishableEntity is owned by its transactor`() {
        val failures = PublishableEntityOwnershipDetector.detectMissingOwnership(
            defaultTransactorEntities = setOf(),
            customTransactorEntities = mapOf(CustomTransactorId.CRDB_DEFAULT_CUSTOM to setOf(PublishedEntity::class.java)),
            ownedEntities = mapOf(PublishedEntity::class.java to CustomTransactorId.CRDB_DEFAULT_CUSTOM),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `no failures when a PublishableEntity is also on the default transactor`() {
        val failures = PublishableEntityOwnershipDetector.detectMissingOwnership(
            defaultTransactorEntities = setOf(PublishedEntity::class.java),
            customTransactorEntities = mapOf(CustomTransactorId.CRDB_DEFAULT_CUSTOM to setOf(PublishedEntity::class.java)),
            ownedEntities = mapOf(),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `no failures for a custom-only entity that is not a PublishableEntity`() {
        val failures = PublishableEntityOwnershipDetector.detectMissingOwnership(
            defaultTransactorEntities = setOf(),
            customTransactorEntities = mapOf(CustomTransactorId.CRDB_DEFAULT_CUSTOM to setOf(PlainEntity::class.java)),
            ownedEntities = mapOf(),
        )

        assertThat(failures).isEmpty()
    }

    @Test
    fun `reports a custom-only PublishableEntity that no transactor owns`() {
        val failures = PublishableEntityOwnershipDetector.detectMissingOwnership(
            defaultTransactorEntities = setOf(),
            customTransactorEntities = mapOf(CustomTransactorId.MYSQL_DEFAULT_CUSTOM to setOf(PublishedEntity::class.java)),
            ownedEntities = mapOf(),
        )

        assertThat(failures).containsExactly(
            "${PublishedEntity::class.java.name} is registered on MYSQL_DEFAULT_CUSTOM but not on the default " +
                "transactor; list it in ownedPublishableEntities",
        )
    }

    @Test
    fun `reports an owned entity that is not a PublishableEntity`() {
        val failures = PublishableEntityOwnershipDetector.detectMissingOwnership(
            defaultTransactorEntities = setOf(),
            customTransactorEntities = mapOf(CustomTransactorId.CRDB_DEFAULT_CUSTOM to setOf(PlainEntity::class.java)),
            ownedEntities = mapOf(PlainEntity::class.java to CustomTransactorId.CRDB_DEFAULT_CUSTOM),
        )

        assertThat(failures).containsExactly(
            "${PlainEntity::class.java.name} is in ownedPublishableEntities but is not a PublishableEntity",
        )
    }

    @Test
    fun `reports an entity owned by a custom transactor the service does not install`() {
        val failures = PublishableEntityOwnershipDetector.detectMissingOwnership(
            defaultTransactorEntities = setOf(PublishedEntity::class.java),
            customTransactorEntities = mapOf(),
            ownedEntities = mapOf(PublishedEntity::class.java to CustomTransactorId.CRDB_DEFAULT_CUSTOM),
        )

        assertThat(failures).containsExactly(
            "${PublishedEntity::class.java.name} is owned by CRDB_DEFAULT_CUSTOM, which this service does not install",
        )
    }

    private interface PublishedEntity : DbEntity, PublishableEntity<Event>

    private interface PlainEntity : DbEntity
}
