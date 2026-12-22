package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.catalogs.product_listing_quality.DbCatalogsListingQualityMigratingProductReference
import com.faire.catalogs.product_listing_quality.api.DbListingQualityProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ProductImageViews
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.castAs
import com.faire.persistence.references.DbEntityReference
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.Table
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

/**
 * Implements a read-only projection of a limited set of fields for accessing Product instances.
 *
 * This entity should be used over [DbCatalogProduct] as it pulls *significantly* fewer columns than the full
 * entity.
 */
@YawnEntity
@BatchSize(size = 100)
@Entity(name = "catalogs_listing_quality_product_view")
@Table(name = "products")
@EntityListeners(ReadOnlyEntity::class)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
class DbCatalogsListingQualityProductReference internal constructor() :
    DbEntity,
    DbEntityReference<DbCatalogsListingQualityProductReference>,
    DbExposedEntity<PRODUCT>,
    SerializableForHibernateBugHHH7668,
    DbCatalogsListingQualityMigratingProductReference {

    @Column(updatable = false, insertable = false, nullable = false)
    override lateinit var id: Id<DbCatalogsListingQualityProductReference>
        protected set

    @Column(updatable = false, insertable = false, nullable = false)
    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT>
        protected set

    @Column(name = "brand_token", insertable = false, updatable = false, nullable = false)
    override lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    override var description: String? = null
        protected set

    @Column
    private lateinit var name: String

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbListingQualityImageReference::class)
    @JoinTable(
        name = "product_image_joins",
        joinColumns = [JoinColumn(name = "product_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token", referencedColumnName = "token")],
    )
    override var images: Set<DbListingQualityImageReference> = setOf()
        protected set

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbCatalogsListingQualityProductOptionReference::class)
    @JoinColumn(name = "productToken", referencedColumnName = "token")
    override var options: List<DbCatalogsListingQualityProductOptionReference> = listOf()

    override fun getUntranslatedName(): String {
        return name
    }

    override fun getBestImage(): DbImageEntity? {
        return ProductImages.selectImage(
            candidates = images.asProductImageCandidates(ProductImages.Relationship.DIRECT_PRODUCT),
            selection = ProductImages.Selection.PRIMARY_WITHIN_SCOPE,
            imageView = ProductImageViews.dbImageEntity,
        ) ?: ProductImages.selectImage(
            candidates = options.flatMap { option ->
                option.images.asProductImageCandidates(ProductImages.Relationship.OPTION_IN_PRODUCT_CONTEXT)
            },
            selection = ProductImages.Selection.PRODUCT_PRIMARY,
            imageView = ProductImageViews.dbImageEntity,
        )
    }

    override fun getNonDeletedOptions(): List<DbCatalogsListingQualityProductOptionReference> {
        return options.filter { it.lifecycleState != Product.LifecycleState.SOFT_DELETED }
    }

    internal constructor(
        dbProduct: DbListingQualityProduct,
    ) : this() {
        this.id = dbProduct.id.castAs()
        this.token = dbProduct.token
        this.brandToken = dbProduct.brandToken
        this.name = dbProduct.getUntranslatedName()
        this.description = dbProduct.description
    }

    companion object {
        @OptIn(ExperimentalContracts::class)
        fun DbCatalogsListingQualityMigratingProductReference.asServiceEntity(): DbCatalogsListingQualityProductReference {
            contract { returns() implies (this@asServiceEntity is DbCatalogsListingQualityProductReference) }
            return this as DbCatalogsListingQualityProductReference
        }

        fun DbListingQualityProduct.toCatalogsListingQualityProductReference(): DbCatalogsListingQualityProductReference =
            DbCatalogsListingQualityProductReference(this)
    }
}

private fun Iterable<DbImageEntity>.asProductImageCandidates(
    relationship: ProductImages.Relationship,
): List<ProductImages.Candidate<DbImageEntity>> {
    return map { image ->
        ProductImages.Candidate(
            image = image,
            relationship = relationship,
        )
    }
}
