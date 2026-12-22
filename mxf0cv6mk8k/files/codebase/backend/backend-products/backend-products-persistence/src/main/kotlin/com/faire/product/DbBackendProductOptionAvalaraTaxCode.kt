// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.tax.ProductOptionAvalaraTaxCodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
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
@Table(name = "product_option_avalara_tax_codes")
@TagProductArea(ProductArea.TAXES)
class DbBackendProductOptionAvalaraTaxCode internal constructor() :
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<ProductOptionAvalaraTaxCodeEvent> {

    @Transient
    override val id: Id<DbBackendProductOptionAvalaraTaxCode> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "product_option_token", nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    // TODO: Change to an enum for strong typing.
    @Column(name = "avalara_tax_code", nullable = false)
    lateinit var avalaraTaxCode: String
        protected set

    // TODO: Change to an enum for strong typing.
    @Column(nullable = false)
    lateinit var source: String
        protected set

    @Column(name = "batch_id")
    var batchId: String? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    override fun sync(event: ProductOptionAvalaraTaxCodeEvent) {
        productOptionToken = event.productOptionToken
        avalaraTaxCode = event.avalaraTaxCode
        source = event.source
        batchId = event.batchId
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductOptionAvalaraTaxCodeEvent) = Unit
}
