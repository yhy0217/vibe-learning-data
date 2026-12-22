// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.products.ProductCertificationEvent
import com.faire.proto.data.ProductCertificationType
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@TagProductArea(ProductArea.SHIPPING)
@Entity
@Table(name = "product_certifications")
@YawnEntity
class DbBackendProductCertification internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<TokenType.PRODUCT_CERTIFICATION>,
    DbReplicatedEntity<ProductCertificationEvent> {
    @javax.persistence.Id
    @Column(updatable = false, unique = true)
    override lateinit var token: Token<TokenType.PRODUCT_CERTIFICATION>
        protected set

    @Transient
    override val id: Id<DbBackendProductCertification> = Id.of(0)

    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var certificationType: ProductCertificationType
        protected set

    @Column(nullable = true)
    var deletedAt: DateTime? = null
        internal set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0L

    override fun sync(event: ProductCertificationEvent) {
        token = event.token
        productToken = event.productToken
        certificationType = event.certificationType
        deletedAt = event.deletedAt
    }

    override fun initialize(
        session: WriteSession,
        event: ProductCertificationEvent,
    ) {
        token = event.token
        productToken = event.productToken
        certificationType = event.certificationType
        deletedAt = event.deletedAt
    }
}
