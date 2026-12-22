package com.faire.product.fulfillment

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_option_fulfillment_preferences")
class DbBackendProductOptionFulfillmentPreferences :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductOptionFulfillmentPreferencesEvent> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBackendProductOptionFulfillmentPreferences>
        protected set

    @javax.persistence.Id
    @Column(name = "product_option_token", nullable = false, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    var fulfilledByFaireOutOfStockBehavior: FulfilledByFaireOutOfStockBehavior = FulfilledByFaireOutOfStockBehavior.STOP_SELLING
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "source_version", nullable = false)
    override var sourceVersion: Long = 0

    override fun initialize(session: WriteSession, event: ProductOptionFulfillmentPreferencesEvent) {
        this.id = Id.generate()
        this.productOptionToken = event.productOptionToken
    }

    override fun sync(event: ProductOptionFulfillmentPreferencesEvent) {
        this.sourceVersion = event.version
    }

    override fun parentEntities(): List<DbEntity> = listOf()
}
