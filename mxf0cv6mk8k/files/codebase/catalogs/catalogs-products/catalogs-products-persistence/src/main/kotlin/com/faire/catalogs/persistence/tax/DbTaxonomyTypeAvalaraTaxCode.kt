package com.faire.catalogs.persistence.tax

import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.catalogs.products.tax.TaxonomyTypeAvalaraTaxCodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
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
import javax.persistence.Transient
import javax.persistence.Version

@TagProductArea(ProductArea.TAXES)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "taxonomy_type_avalara_tax_codes")
class DbTaxonomyTypeAvalaraTaxCode :
    DbTimestampedEntity,
    DbEntity,
    PublishableEntity<TaxonomyTypeAvalaraTaxCodeEvent> {
    @get:Transient
    override val id: Id<DbTaxonomyTypeAvalaraTaxCode>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false)
    lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "taxonomyTypeToken", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var taxonomyType: DbCatalogTaxonomyType? = null
        protected set

    @Column(nullable = false)
    lateinit var avalaraTaxCode: String
        protected set

    @Column(nullable = false)
    var isRisky: Boolean = false
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    private constructor(
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
        avalaraTaxCode: String,
        isRisky: Boolean,
    ) : super() {
        this.taxonomyTypeToken = taxonomyTypeToken
        this.avalaraTaxCode = avalaraTaxCode
        this.isRisky = isRisky
    }

    override fun getEvent(wireAdapter: WireAdapter): TaxonomyTypeAvalaraTaxCodeEvent {
        return TaxonomyTypeAvalaraTaxCodeEvent(
            taxonomyTypeToken = taxonomyTypeToken,
            avalaraTaxCode = avalaraTaxCode,
            isRisky = isRisky,
            version = version,
        )
    }

    fun updateAvalaraTaxCode(code: String) {
        avalaraTaxCode = code
    }

    fun setIsRisky(isRisky: Boolean) {
        this.isRisky = isRisky
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            taxonomyTypeToken: Token<TAXONOMY_TYPE>,
            avalaraTaxCode: String,
            isRisky: Boolean,
        ): DbTaxonomyTypeAvalaraTaxCode {
            return session.save(
                DbTaxonomyTypeAvalaraTaxCode(
                    taxonomyTypeToken = taxonomyTypeToken,
                    avalaraTaxCode = avalaraTaxCode,
                    isRisky = isRisky,
                ),
            )
        }
    }
}
