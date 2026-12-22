package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.catalogs.product_listing_quality.DbCatalogsListingQualityMigratingProductOptionReference
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.references.DbEntityReference
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.Table
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

/**
 * Implements a read-only projection of a limited set of fields for accessing ProductOption instances.
 *
 * This entity should be used over [DbProductOption] as it pulls *significantly* fewer columns than the full
 * entity.
 */
@YawnEntity
@BatchSize(size = 100)
@Entity(name = "catalogs_listing_quality_product_option_view")
@Table(name = "product_options")
@EntityListeners(ReadOnlyEntity::class)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class DbCatalogsListingQualityProductOptionReference internal constructor() :
    DbEntity,
    DbEntityReference<DbCatalogsListingQualityProductOptionReference>,
    DbExposedEntity<PRODUCT_OPTION>,
    SerializableForHibernateBugHHH7668,
    DbCatalogsListingQualityMigratingProductOptionReference {

    @Column(updatable = false, insertable = false, nullable = false)
    override lateinit var id: Id<DbCatalogsListingQualityProductOptionReference>
        protected set

    @Column(name = "token", nullable = false, insertable = true, updatable = false)
    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column(name = "productToken", nullable = false, insertable = true, updatable = false)
    override lateinit var productToken: Token<PRODUCT>

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var lifecycleState: Product.LifecycleState

    @Column
    override var brandCode: String? = null

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbListingQualityImageReference::class)
    @JoinTable(
        name = "product_option_image_joins",
        joinColumns = [JoinColumn(name = "product_option_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token", referencedColumnName = "token")],
    )
    override var images = setOf<DbListingQualityImageReference>()

    companion object {
        @OptIn(ExperimentalContracts::class)
        fun DbCatalogsListingQualityMigratingProductOptionReference.asServiceEntity():
            DbCatalogsListingQualityProductOptionReference {
            contract { returns() implies (this@asServiceEntity is DbCatalogsListingQualityProductOptionReference) }
            return this as DbCatalogsListingQualityProductOptionReference
        }
    }
}
