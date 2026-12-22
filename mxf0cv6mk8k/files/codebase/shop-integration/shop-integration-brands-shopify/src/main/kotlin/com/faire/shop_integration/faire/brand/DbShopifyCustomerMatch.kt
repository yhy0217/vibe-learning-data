package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity
@YawnEntity
@Table(name = "shopify_customer_matches")
internal class DbShopifyCustomerMatch() : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbShopifyCustomerMatch>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var brand_link: DbBrandLink
        protected set

    @Column(nullable = false)
    lateinit var retailer_token: Token<RETAILER>
        protected set

    @Column(nullable = false)
    var shopify_id: Long = 0

    constructor(brandLink: DbBrandLink, retailerToken: Token<RETAILER>, shopifyId: Long) : this() {
        this.brand_link = brandLink
        this.retailer_token = retailerToken
        this.shopify_id = shopifyId
    }
}
