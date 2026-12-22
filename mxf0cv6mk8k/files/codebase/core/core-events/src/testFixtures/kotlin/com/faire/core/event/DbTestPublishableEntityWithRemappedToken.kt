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
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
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
@Entity(name = "test_publishable_entity_remapped_pk")
@Table(name = "test_publishable_entity_remapped_pk")
internal class DbTestPublishableEntityWithRemappedToken internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TEST_TYPE>,
    PublishableEntity<TestPublishableEntityEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestPublishableEntityWithRemappedToken>

    @MigratingId
    @Column(name = "brand_token", updatable = false, nullable = false)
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

    @Column
    var productCollectionToken: Token<TEST_TYPE>? = null

    @Column
    var checkedOutAt: DateTime? = null

    @Column(nullable = false)
    var quantity: Long = 1

    override fun getEvent(wireAdapter: WireAdapter): TestPublishableEntityEvent {
        return TestPublishableEntityEvent(
            name = namedEntity.name,
            active = active,
            country = country,
            token = token,
        )
    }
}
