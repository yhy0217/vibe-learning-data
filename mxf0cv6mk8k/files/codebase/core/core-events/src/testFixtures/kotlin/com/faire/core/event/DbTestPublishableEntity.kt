package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTestEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@EventStreamName("test-publishable-entities")
internal data class TestPublishableEntityEvent(
    val name: String,
    val active: Boolean,
    val country: Country,
    val token: Token<TEST_TYPE>,
    override val emittingService: ServiceName? = null,
) : MigratingEvent {
    override fun shardingKey(): String = name
}

@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_publishable_entity")
@Table(name = "test_publishable_entity")
internal class DbTestPublishableEntity internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TEST_TYPE>,
    PublishableEntity<TestPublishableEntityEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestPublishableEntity>

    @MigratingId
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    override var version: Long = 0

    @Column
    var active: Boolean = true

    @Embedded
    var namedEntity: DbEmbeddableNamedEntity = DbEmbeddableNamedEntity()
        protected set

    @Column(length = 3)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = true)
    var other: DbTestEntity? = null

    override fun getEvent(wireAdapter: WireAdapter): TestPublishableEntityEvent {
        return TestPublishableEntityEvent(
            name = namedEntity.name,
            active = active,
            country = country,
            token = token,
        )
    }
}
