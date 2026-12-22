package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import javax.persistence.Id as JpaId

@EventStreamName("test-token-keyed-migrating-entities")
internal data class TestTokenKeyedMigratingEntityEvent(
    override val token: Token<TEST_TYPE>,
    override val version: Long,
    override val emittingService: ServiceName? = null,
) : VersionedEntityEvent, ExposedEntityEvent<TEST_TYPE>, MigratingEvent {
    override fun shardingKey(): String = token.toString()
}

@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_token_keyed_migrating_entity")
@Table(name = "test_token_keyed_migrating_entity")
internal class DbTestTokenKeyedMigratingEntity internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TEST_TYPE>,
    PublishableEntity<TestTokenKeyedMigratingEntityEvent>,
    DbMigratingReplicatedEntity<TestTokenKeyedMigratingEntityEvent> {

    @Transient
    override val id: Id<DbTestTokenKeyedMigratingEntity> = Id.of(0)

    @JpaId
    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    override var version: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    @Column
    override var sourceVersion: Long = 0

    override fun getEvent(wireAdapter: WireAdapter): TestTokenKeyedMigratingEntityEvent {
        return TestTokenKeyedMigratingEntityEvent(
            token = token,
            version = version,
        )
    }

    override fun sync(event: TestTokenKeyedMigratingEntityEvent) {
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TestTokenKeyedMigratingEntityEvent) = Unit
}
