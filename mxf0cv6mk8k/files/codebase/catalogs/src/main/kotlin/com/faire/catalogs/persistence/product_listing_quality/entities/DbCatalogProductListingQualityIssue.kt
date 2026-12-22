package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Entity
@Table(name = "product_listing_quality_issues")
class DbCatalogProductListingQualityIssue() : DbTimestampedEntity(), DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductListingQualityIssue>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productListingQualityMetrics: DbCatalogProductListingQualityMetrics
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var productListingQualityIssueType: ProductListingQualityIssueType
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.LISTING_QUALITY_ISSUES)
    @Column
    var active: Boolean = false

    constructor(
        productListingQualityMetrics: DbCatalogProductListingQualityMetrics,
        productListingQualityIssueType: ProductListingQualityIssueType,
    ) : this() {
        this.id = Id.generate()
        this.productListingQualityMetrics = productListingQualityMetrics
        this.productListingQualityIssueType = productListingQualityIssueType
    }
}
