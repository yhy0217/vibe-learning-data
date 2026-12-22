package com.faire.taxonomy

import com.faire.catalogs.taxonomy.ProductTaxonomyTypeSourceEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.references.DbProductReference
import com.faire.proto.data.ProductTaxonomyTypeSource.Status
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.TAXONOMY)
@Entity(name = "product_taxonomy_type_sources")
@Table(name = "product_taxonomy_type_sources")
class DbBackendProductTaxonomyTypeSource :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductTaxonomyTypeSourceEvent> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductTaxonomyTypeSource>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    private lateinit var product: DbProductReference

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: Status

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    val brandToken: Token<BRAND>
        get() = product.accessReplicatedAsNotNull().brandToken

    override fun initialize(session: WriteSession, event: ProductTaxonomyTypeSourceEvent) {
        this.id = Id.generate()
    }

    override fun sync(event: ProductTaxonomyTypeSourceEvent) {
        productToken = event.productToken
        status = event.status
    }
}
