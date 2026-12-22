package com.faire.shop_integration.link.brand

import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollection
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@LoggedEntity
@Entity
@YawnEntity
@Table(name = "brand_link_shopify_performance_tracking_settings")
internal class DbBrandLinkShopifyPerformanceTrackingSetting : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandLinkShopifyPerformanceTrackingSetting>

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var brandLink: DbBrandLink
        protected set

    @Column
    var shareShopifyPerformanceDataWithFaire: Boolean = false

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = true, name = "shopify_collection_for_performance_tracking_id")
    var shopifyCollection: DbShopifyCollection? = null

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            shareShopifyPerformanceTrackingWithFaire: Boolean,
        ): DbBrandLinkShopifyPerformanceTrackingSetting {
            val dbBrandLinkShopifyPerformanceTrackingSetting = DbBrandLinkShopifyPerformanceTrackingSetting().apply {
                brandLink = dbBrandLink
                shareShopifyPerformanceDataWithFaire = shareShopifyPerformanceTrackingWithFaire
            }

            session.save(dbBrandLinkShopifyPerformanceTrackingSetting)

            return dbBrandLinkShopifyPerformanceTrackingSetting
        }
    }
}
