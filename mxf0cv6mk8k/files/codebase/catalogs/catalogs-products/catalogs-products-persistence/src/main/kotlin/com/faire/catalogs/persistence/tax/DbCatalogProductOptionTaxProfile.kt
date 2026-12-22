package com.faire.catalogs.persistence.tax

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.tax.entities.DbCatalogProductTaxProfile
import com.faire.catalogs.products.tax.ProductOptionTaxProfileEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import com.google.common.hash.HashCode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.TAXES)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "product_option_tax_profiles")
class DbCatalogProductOptionTaxProfile :
    DbTimestampedEntity,
    DbEntity,
    PublishableEntity<ProductOptionTaxProfileEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductOptionTaxProfile>
        protected set

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productOptionToken", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var productOption: DbCatalogProductOption? = null
        protected set

    val brandToken: Token<BRAND>
        get() = productOption!!.brandToken

    @Column(name = "product_tax_profile_reduced_rate_hash", nullable = true)
    var reduceRatesSha256Hash: ByteArray? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_tax_profile_reduced_rate_hash",
        referencedColumnName = "reduce_rates_sha256_hash",
        nullable = true,
        insertable = false,
        updatable = false,
    )
    @NotFound(action = NotFoundAction.IGNORE)
    var productTaxProfile: DbCatalogProductTaxProfile? = null
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    private constructor(dbProductOption: DbCatalogProductOption, reduceRatesSha256Hash: ByteArray?) : super() {
        this.id = Id.generate()
        this.productOptionToken = dbProductOption.token
        this.productOption = dbProductOption
        this.reduceRatesSha256Hash = reduceRatesSha256Hash
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductOptionTaxProfileEvent {
        return ProductOptionTaxProfileEvent(
            reducedRatesSha256Hash = reduceRatesSha256Hash?.let { HashCode.fromBytes(it).toString() },
            version = version,
            productOptionToken = productOptionToken,
            brandToken = brandToken,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            dbProductOption: DbCatalogProductOption,
            reduceRatesSha256Hash: ByteArray?,
        ): DbCatalogProductOptionTaxProfile {
            return session.save(DbCatalogProductOptionTaxProfile(dbProductOption, reduceRatesSha256Hash))
        }
    }
}
