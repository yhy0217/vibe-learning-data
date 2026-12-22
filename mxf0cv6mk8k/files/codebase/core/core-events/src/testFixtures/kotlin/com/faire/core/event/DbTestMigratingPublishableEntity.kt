package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbDisplayableEntity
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
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@EventStreamName("test-migrating-publishable-entities")
internal data class TestMigratingPublishableEntityEvent(
    val name: String,
    val active: Boolean,
    val country: Country,
    override val token: Token<TEST_TYPE>,
    override val version: Long,
    override val emittingService: ServiceName? = null,
    override var performCerReplication: Boolean? = true,
) : GerCerVersionedEntityEvent, ExposedEntityEvent<TEST_TYPE>, MigratingEvent {
    override fun shardingKey(): String = name
}

@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_migrating_publishable_entity")
@Table(name = "test_migrating_publishable_entity")
internal class DbTestMigratingPublishableEntity internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TEST_TYPE>,
    PublishableEntity<TestMigratingPublishableEntityEvent>,
    DbMigratingReplicatedEntity<TestMigratingPublishableEntityEvent>,
    DbDisplayableEntity<DbTestImage> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestMigratingPublishableEntity>

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    // This is the important feature of DbMigratingReplicatedEntity.
    @Transient
    override var wasReplicated: Boolean = false

    @Column
    var active: Boolean = true

    @Embedded
    var namedEntity: DbEmbeddableNamedEntity = DbEmbeddableNamedEntity()
        protected set

    @Column(length = 3)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "test_migrating_publishable_entity_images",
        joinColumns = [JoinColumn(name = "test_migrating_publishable_entity_id")],
        inverseJoinColumns = [JoinColumn(name = "image_id")],
    )
    override var images = mutableSetOf<DbTestImage>()

    override fun getEvent(wireAdapter: WireAdapter): TestMigratingPublishableEntityEvent {
        return TestMigratingPublishableEntityEvent(
            name = namedEntity.name,
            active = active,
            country = country,
            token = token,
            version = version,
            performCerReplication = true,
        )
    }

    override fun sync(event: TestMigratingPublishableEntityEvent) {
        namedEntity.name = event.name
        active = event.active
        country = event.country
        token = event.token
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TestMigratingPublishableEntityEvent) = Unit

    override fun setImages(images: Collection<DbTestImage>): DbTestMigratingPublishableEntity {
        this.images = images.toMutableSet()
        return this
    }
}
