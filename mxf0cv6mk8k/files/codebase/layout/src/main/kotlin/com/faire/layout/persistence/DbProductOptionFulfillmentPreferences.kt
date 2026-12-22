package com.faire.layout.persistence

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_option_fulfillment_preferences")
internal class DbProductOptionFulfillmentPreferences : DbReplicatedEntity<ProductOptionFulfillmentPreferencesEvent> {
    @Transient
    override val id: Id<DbProductOptionFulfillmentPreferences> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "fulfilled_by_faire_out_of_stock_behavior", nullable = false)
    @Enumerated(value = EnumType.STRING)
    var fulfilledByFaireOutOfStockBehavior: FulfilledByFaireOutOfStockBehavior =
        FulfilledByFaireOutOfStockBehavior.STOP_SELLING
        protected set

    override fun sync(event: ProductOptionFulfillmentPreferencesEvent) {
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductOptionFulfillmentPreferencesEvent) {
        productOptionToken = event.productOptionToken
    }
}
