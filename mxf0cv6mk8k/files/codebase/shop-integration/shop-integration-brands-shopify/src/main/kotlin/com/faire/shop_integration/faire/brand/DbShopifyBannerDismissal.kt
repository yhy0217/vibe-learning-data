package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.shop_integration.ShopifySalesChannelBannerType
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.YawnEntity
import java.time.Instant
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

@TagProductArea(ProductArea.BRAND_SHOPIFY_HOME)
@Entity
@Table(name = "shopify_banner_dismissals")
@YawnEntity
internal class DbShopifyBannerDismissal(
    brandLink: DbBrandLink,
    bannerType: ShopifySalesChannelBannerType,
    dismissedAt: Instant?,
) : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbShopifyBannerDismissal>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    var brandLink: DbBrandLink = brandLink

    @Column
    @Enumerated(value = EnumType.STRING)
    var bannerType: ShopifySalesChannelBannerType = bannerType

    @Column
    var dismissedAt: Instant? = dismissedAt

    @Column
    @Version
    var version: Long = 0
        protected set
}
