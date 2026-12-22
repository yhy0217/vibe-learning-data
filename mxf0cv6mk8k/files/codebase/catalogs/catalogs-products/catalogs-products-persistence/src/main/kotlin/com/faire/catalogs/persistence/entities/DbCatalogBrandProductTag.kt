@file:TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)

package com.faire.catalogs.persistence.entities

import com.faire.catalogs.client.events.BrandProductTagEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandProductTag
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@LoggedEntity
@Table(name = "brand_product_tags")
class DbCatalogBrandProductTag :
    DbTimestampedEntity,
    PublishableEntity<BrandProductTagEvent>,
    DbExposedEntity<BRAND_PRODUCT_TAG>,
    Wireable<BrandProductTag> {
    @Column(updatable = false, nullable = false)
    override lateinit var id: Id<DbCatalogBrandProductTag>
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_PRODUCT_TAG>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column(name = "source_version")
    var sourceVersion: Long = 0

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column
    lateinit var name: String
        protected set

    @Column(name = "name_lower", insertable = false, updatable = false)
    lateinit var nameLower: String
        protected set

    @Column
    var deleted: Boolean = false

    private constructor(name: String, brandToken: Token<BRAND>) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.brandToken = brandToken
        this.name = name
    }

    fun delete() {
        deleted = true
    }

    fun undelete() {
        deleted = false
    }

    override fun toWire(wireAdapter: WireAdapter): BrandProductTag {
        return BrandProductTag(
            token = token.id,
            brandToken = brandToken.id,
            name = name,
        )
    }

    override fun getEvent(wireAdapter: WireAdapter): BrandProductTagEvent {
        return BrandProductTagEvent(
            token = token,
            version = version,
            brandToken = brandToken,
            name = name,
            deleted = deleted,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            name: String,
            brandToken: Token<BRAND>,
        ): DbCatalogBrandProductTag {
            return session.save(DbCatalogBrandProductTag(name = name, brandToken = brandToken))
        }
    }
}
