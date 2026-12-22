// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.client.events.BrandProductTagEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandProductTag
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@LoggedEntity
@Table(name = "brand_product_tags")
class DbBackendBrandProductTag :
    DbTimestampedEntity(),
    DbReplicatedEntity<BrandProductTagEvent>,
    DbExposedEntity<BRAND_PRODUCT_TAG>,
    Wireable<BrandProductTag> {
    @javax.persistence.Id
    override lateinit var id: Id<DbBackendBrandProductTag>
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_PRODUCT_TAG>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column
    lateinit var name: String
        protected set

    @Column
    var deleted: Boolean = false

    override fun toWire(wireAdapter: WireAdapter): BrandProductTag {
        return BrandProductTag(
            token = token.id,
            brandToken = brandToken.id,
            name = name,
        )
    }

    override fun sync(event: BrandProductTagEvent) {
        token = event.token
        sourceVersion = event.version
        brandToken = event.brandToken
        deleted = event.deleted
        name = event.name
    }

    override fun initialize(session: WriteSession, event: BrandProductTagEvent) {
        id = Id.generate()
    }
}
