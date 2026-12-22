package com.faire.shipping.backend_views

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.shipping.persistence.entities.DbShippingBrandBase
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Transient

/**
 * MySQL-schema fixture for the monolith's `brands` table, used by shipping's MySQL-backed tests.
 *
 * Shares its column layout with [com.faire.shipping.persistence.entities.DbShippingBrand] via [DbShippingBrandBase]. It exists
 * separately because the MySQL table is keyed on an auto-increment `id` and has no `source_version` column, so the
 * CockroachDB entity cannot be mapped against it. Only one writable entity per table may be bound in a given
 * application, so `TestShippingPersistenceModule` binds this twin for MySQL tests and the CRDB entity for CRDB tests.
 * Rows are seeded by consuming [BrandEvent] ([ShippingBrandSeeder]) rather than inserting directly.
 */
@YawnEntity
@Entity(name = "test_shipping_brands_view")
@Table(name = "brands")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingBrand internal constructor() :
    DbShippingBrandBase(),
    DbExposedEntity<TokenType.BRAND>,
    DbReplicatedEntity<BrandEvent>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestShippingBrand>

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<TokenType.BRAND>
        protected set

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: BrandEvent) {
        token = event.token
        applyBrandFields(event)
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandEvent) = Unit
}
