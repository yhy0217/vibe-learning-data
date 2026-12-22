// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.tax.TaxonomyTypeAvalaraTaxCodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@LoggedEntity
@Table(name = "taxonomy_type_avalara_tax_codes")
@TagProductArea(ProductArea.TAXES)
class DbBackendTaxonomyTypeAvalaraTaxCode internal constructor() :
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<TaxonomyTypeAvalaraTaxCodeEvent> {

    @Transient
    override val id: Id<DbBackendTaxonomyTypeAvalaraTaxCode> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "taxonomy_type_token", nullable = false)
    lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
        protected set

    @Column(name = "avalara_tax_code", nullable = false)
    lateinit var avalaraTaxCode: String
        protected set

    @Column(name = "is_risky", nullable = false)
    var isRisky: Boolean = false
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    override fun sync(event: TaxonomyTypeAvalaraTaxCodeEvent) {
        taxonomyTypeToken = event.taxonomyTypeToken
        avalaraTaxCode = event.avalaraTaxCode
        isRisky = event.isRisky
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: TaxonomyTypeAvalaraTaxCodeEvent) = Unit
}
