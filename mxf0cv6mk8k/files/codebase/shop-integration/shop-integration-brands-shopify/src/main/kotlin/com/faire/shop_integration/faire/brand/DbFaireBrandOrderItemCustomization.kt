package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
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
@Table(name = "faire_brand_order_item_customizations")
@YawnEntity
internal class DbFaireBrandOrderItemCustomization() : DbEntity, DbTimestampedEntity() {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandOrderItemCustomization>

    @Column(nullable = false, updatable = false)
    lateinit var token: Token<ITEM_CUSTOMIZATION>

    @Column(nullable = false)
    lateinit var type: String

    @Column(nullable = false)
    var value: String = ""
        set(v) {
            // truncate long strings
            field = v.take(255)
        }

    @Column
    var label: String? = null
        set(v) {
            field = v?.take(255)
        }

    @Column
    var fileUrl: String? = null
        set(v) {
            field = v?.take(512)
        }

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var order_item: DbFaireBrandOrderItem
        protected set

    @Column(nullable = false)
    var deleted: Boolean = false

    constructor(
        token: Token<ITEM_CUSTOMIZATION>,
        type: String,
        value: String,
        label: String?,
        fileUrl: String?,
        dbOrderItem: DbFaireBrandOrderItem,
    ) : this() {
        this.token = token
        this.type = type
        this.value = value
        this.label = label
        this.fileUrl = fileUrl
        this.order_item = dbOrderItem
    }
}
