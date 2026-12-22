// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.tax.ProductOptionTaxProfileEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.yawn.YawnEntity
import com.google.common.hash.HashCode
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@LoggedEntity
@Table(name = "product_option_tax_profiles")
@TagProductArea(ProductArea.TAXES)
class DbBackendProductOptionTaxProfile internal constructor() :
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<ProductOptionTaxProfileEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbBackendProductOptionTaxProfile>
        protected set

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", insertable = false, updatable = false)
    var productOption: DbBackendProductOption? = null
        protected set

    val brandToken: Token<BRAND>
        get() = productOption.accessReplicatedAsNotNull().brandToken

    @Column(name = "product_option_token")
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_tax_profile_reduced_rate_hash",
        referencedColumnName = "reduce_rates_sha256_hash",
        nullable = true,
        insertable = false,
        updatable = false,
    )
    @NotFound(action = NotFoundAction.IGNORE)
    var productTaxProfile: DbProductTaxProfile? = null
        protected set

    @Column(name = "product_tax_profile_reduced_rate_hash", nullable = true)
    var reduceRatesSha256Hash: ByteArray? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    override fun sync(event: ProductOptionTaxProfileEvent) {
        reduceRatesSha256Hash = event.reducedRatesSha256Hash?.let { HashCode.fromString(it).asBytes() }
        sourceVersion = event.version
        productOptionToken = event.productOptionToken
    }

    /**
     * This is required because of [RecalculateTaxOnBrandOrdersWithProductJobHandler] which needs the
     * option populated even on the initial sync so that it can retrieve the product token.
     * This should be replaced by adding the product token to the entity and event and using
     * that directly in the listener rather than via the option
     */
    override fun syncChildEntities(session: WriteSession, event: ProductOptionTaxProfileEvent) {
        if (productOption == null) {
            productOption = ProductOptionQueries.findByToken(session, event.productOptionToken)
        }
    }

    override fun initialize(session: WriteSession, event: ProductOptionTaxProfileEvent) {
        this.id = Id.generate()
    }
}
