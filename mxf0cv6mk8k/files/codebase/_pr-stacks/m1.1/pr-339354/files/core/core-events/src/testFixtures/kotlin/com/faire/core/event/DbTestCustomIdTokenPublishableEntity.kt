package com.faire.core.event

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.TEST_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version
import javax.persistence.Id as JpaId

@YawnEntity
@TagProductArea(ProductArea.EVENTS)
@Entity(name = "test_custom_id_token_publishable_entity")
@Table(name = "test_custom_id_token_publishable_entity")
internal class DbTestCustomIdTokenPublishableEntity internal constructor() :
    DbTimestampedEntity(),
    PublishableEntity<TestPublishableEntityEvent> {
    @Transient
    override val id: Id<DbTestCustomIdTokenPublishableEntity> = Id.of(0)

    @JpaId
    @Column(name = "product_option_token", updatable = false, nullable = false)
    lateinit var productOptionToken: Token<TEST_TYPE>

    @Column
    @Version
    override var version: Long = 0

    @Column(nullable = false)
    lateinit var name: String

    @Column
    var active: Boolean = true

    @Column(length = 3)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    override fun getEvent(wireAdapter: WireAdapter): TestPublishableEntityEvent {
        return TestPublishableEntityEvent(
            name = name,
            active = active,
            country = country,
            token = productOptionToken,
        )
    }
}
