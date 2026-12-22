package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_invalid_publishable_entity")
@Table(name = "test_invalid_publishable_entity")
internal class DbTestInvalidPublishableEntity internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TEST_TYPE>,
    PublishableEntity<TestInvalidPublishableEntityEvent>,
    DbReplicatedEntity<TestInvalidPublishableEntityEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestInvalidPublishableEntity>

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var active: Boolean = true

    @Embedded
    var namedEntity: DbEmbeddableNamedEntity = DbEmbeddableNamedEntity()
        protected set

    @Column(length = 3)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    override fun getEvent(wireAdapter: WireAdapter): TestInvalidPublishableEntityEvent {
        return TestInvalidPublishableEntityEvent(
            name = namedEntity.name,
            active = active,
            country = country,
            token = token,
            version = version,
        )
    }

    override fun sync(event: TestInvalidPublishableEntityEvent) {
        namedEntity.name = event.name
        active = event.active
        country = event.country
        token = event.token
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TestInvalidPublishableEntityEvent) = Unit
}

@EventStreamName("test-invalid-publishable-entities")
internal data class TestInvalidPublishableEntityEvent(
    val name: String,
    val active: Boolean,
    val country: Country,
    val token: Token<TEST_TYPE>,
    override val version: Long,
) : VersionedEntityEvent {
    override fun shardingKey(): String = name
}
