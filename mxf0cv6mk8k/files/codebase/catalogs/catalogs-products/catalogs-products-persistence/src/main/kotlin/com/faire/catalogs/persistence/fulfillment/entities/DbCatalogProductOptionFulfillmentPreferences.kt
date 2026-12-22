package com.faire.catalogs.persistence.fulfillment.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.products.fulfillment.FulfillmentPreferences.FulfilledByFaireOutOfStockBehavior
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

/**
 * Fulfillment preferences for a given product option, matching the FulfillmentPreferences proto.
 *
 * Tracks the product option, the owning brand, and the out-of-stock behavior. Fulfillment barcodes live in
 * [DbCatalogProductOptionFulfillmentBarcode].
 */
@YawnEntity
@Entity
@Table(name = "product_option_fulfillment_preferences")
class DbCatalogProductOptionFulfillmentPreferences :
    DbTimestampedEntity,
    PublishableEntity<ProductOptionFulfillmentPreferencesEvent> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogProductOptionFulfillmentPreferences>
        protected set

    @javax.persistence.Id
    @Column(name = "product_option_token", nullable = false, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var productOption: DbCatalogProductOption? = null
        protected set

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "fulfilled_by_faire_out_of_stock_behavior", nullable = false)
    @Enumerated(value = EnumType.STRING)
    var fulfilledByFaireOutOfStockBehavior: FulfilledByFaireOutOfStockBehavior =
        FulfilledByFaireOutOfStockBehavior.STOP_SELLING
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", nullable = false, updatable = false, insertable = false)
    private val fulfillmentBarcodeRows = mutableListOf<DbCatalogProductOptionFulfillmentBarcode>()

    override fun getEvent(wireAdapter: WireAdapter): ProductOptionFulfillmentPreferencesEvent {
        return ProductOptionFulfillmentPreferencesEvent(
            productOptionToken = productOptionToken,
            productToken = productOption!!.productToken,
            brandToken = brandToken,
            version = version,
            fulfillmentBarcodes = fulfillmentBarcodeRows.map { it.fulfillmentBarcode },
            fulfilledByFaireOutOfStockBehavior = fulfilledByFaireOutOfStockBehavior,
        )
    }

    private constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        brandToken: Token<BRAND>,
    ) : super() {
        this.id = Id.generate()
        this.productOptionToken = productOptionToken
        this.brandToken = brandToken
    }

    @Singleton
    class Factory @Inject constructor() {
        private fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            brandToken: Token<BRAND>,
        ): DbCatalogProductOptionFulfillmentPreferences {
            return session.save(
                DbCatalogProductOptionFulfillmentPreferences(
                    productOptionToken,
                    brandToken,
                ),
            )
        }

        fun createOrUpdate(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productOptionToken: Token<PRODUCT_OPTION>,
            existing: DbCatalogProductOptionFulfillmentPreferences?,
        ): DbCatalogProductOptionFulfillmentPreferences {
            require(existing == null || existing.productOptionToken == productOptionToken) {
                "existing preferences belong to ${existing?.productOptionToken}, not $productOptionToken"
            }
            require(existing == null || existing.brandToken == brandToken) {
                "existing preferences belong to brand ${existing?.brandToken}, not $brandToken"
            }

            if (existing != null) return existing

            return create(
                session = session,
                productOptionToken = productOptionToken,
                brandToken = brandToken,
            )
        }
    }
}
