package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityMetricsEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Entity
@Table(name = "product_listing_quality_metrics")
class DbCatalogProductListingQualityMetrics :
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<ProductListingQualityMetricsEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductListingQualityMetrics>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var lastCalculatedProductVersion: Long? = null

    @Column
    lateinit var productToken: Token<PRODUCT>

    @OneToMany(fetch = FetchType.EAGER)
    @JoinColumn(name = "product_listing_quality_metrics_id")
    val allIssues: MutableList<DbCatalogProductListingQualityIssue> = mutableListOf()

    override fun sync(event: ProductListingQualityMetricsEvent) {
        productToken = event.productToken
        sourceVersion = event.version
        lastCalculatedProductVersion = event.lastCalculatedProductVersion
    }

    override fun syncChildEntities(session: WriteSession, event: ProductListingQualityMetricsEvent) {
        createAndAddNewIssueTypes(session, event)
        syncIssuesActive(session, event)
    }

    override fun initialize(session: WriteSession, event: ProductListingQualityMetricsEvent) {
        this.id = Id.generate()
    }

    private fun createAndAddNewIssueTypes(session: WriteSession, event: ProductListingQualityMetricsEvent) {
        val newIssueTypes = event.issues.mapToSet { it.type } - allIssues.mapToSet { it.productListingQualityIssueType }

        for (newIssueType in newIssueTypes) {
            val newIssue = DbCatalogProductListingQualityIssue(this, newIssueType)
            session.save(newIssue)
            allIssues.add(newIssue)
        }
    }

    private fun syncIssuesActive(session: WriteSession, event: ProductListingQualityMetricsEvent) {
        for (issue in allIssues) {
            issue.active = event.issues.single { it.type == issue.productListingQualityIssueType }.active
            session.update(issue)
        }
    }
}
