package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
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
import javax.persistence.Version

// Arbitrary class for the token generic.
internal class TestReplicatedEntity

@EventStreamName("test-replicated-entities")
internal data class TestReplicatedEntityEvent(
    val name: String,
    val active: Boolean,
    val country: Country,
    override val token: Token<TEST_TYPE>,
    override val version: Long,
) : VersionedEntityEvent, ExposedEntityEvent<TEST_TYPE> {
    override fun shardingKey(): String = name
}

@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_replicated_entity")
@Table(name = "test_replicated_entity")
internal class DbTestReplicatedEntity internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TEST_TYPE>,
    DbDisplayableEntity<DbTestImage>,
    DbReplicatedEntity<TestReplicatedEntityEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestReplicatedEntity>

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TEST_TYPE>

    @Column
    @Version
    var version: Long = 0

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

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "test_replicated_entity_images",
        joinColumns = [JoinColumn(name = "test_replicated_entity_id")],
        inverseJoinColumns = [JoinColumn(name = "image_id")],
    )
    override var images = mutableSetOf<DbTestImage>()

    override fun sync(event: TestReplicatedEntityEvent) {
        namedEntity.name = event.name
        active = event.active
        country = event.country
        token = event.token
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TestReplicatedEntityEvent) = Unit

    override fun setImages(images: Collection<DbTestImage>): DbTestReplicatedEntity {
        this.images = images.toMutableSet()
        return this
    }
}
