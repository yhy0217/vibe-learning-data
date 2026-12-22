package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.FLASH_SALE_ITEM
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.flash_sales.FlashSaleItemEvent
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FlashSaleItem
import com.faire.proto.data.Image
import com.faire.yawn.YawnEntity
import com.faire.yawn.query.YawnLockMode
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "flash_sale_items")
@TagProductArea(ProductArea.FLASH_SALES)
internal class DbFlashSaleItem internal constructor() :
    DbExposedEntity<FLASH_SALE_ITEM>,
    DbReplicatedEntity<FlashSaleItemEvent>,
    Wireable<FlashSaleItem> {

    @Transient
    override lateinit var id: Id<DbFlashSaleItem>

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FLASH_SALE_ITEM>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column(name = "flash_sale_token", updatable = false)
    lateinit var flashSaleToken: Token<FLASH_SALE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "flash_sale_token", referencedColumnName = "token", insertable = false, updatable = false)
    private var flashSale: DbFlashSale? = null

    @Column(nullable = false)
    lateinit var returnOrderItemToken: Token<ORDER_ITEM>
        protected set

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(nullable = false)
    var quantity: Long = 0
        protected set

    @Column(nullable = false)
    var currency: CurrencyUnit = CurrencyUnit.USD
        protected set

    @Column(nullable = false)
    private var wholesalePriceMinor: Long = 0

    val wholesalePrice: FaireMoney
        get() = moneyOf(wholesalePriceMinor, currency)

    @Column
    var brandName: String? = null
        protected set

    @Column(nullable = false)
    lateinit var productName: String
        protected set

    @Column(nullable = false)
    lateinit var productOptionName: String
        protected set

    @Column(length = 65536)
    var productDescription: String? = null
        protected set

    @Column(nullable = false)
    var productOptionIsDefault: Boolean = false
        protected set

    @Column(nullable = false)
    private var suggestedRetailPriceCents: Long = 0

    @Column(nullable = false)
    private lateinit var suggestedRetailPriceCurrency: CurrencyUnit

    val suggestedRetailPrice: FaireMoney
        get() = moneyOf(suggestedRetailPriceCents, suggestedRetailPriceCurrency)

    @Column
    var productImageUrl: String? = null
        protected set

    @Column
    var productOptionImageUrl: String? = null
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_image_token")
    var productImage: DbLayoutImage? = null
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_image_token")
    var productOptionImage: DbLayoutImage? = null
        protected set

    override fun initialize(session: WriteSession, event: FlashSaleItemEvent) {
        token = event.token
    }

    override fun sync(event: FlashSaleItemEvent) {
        flashSaleToken = event.flashSaleToken
        returnOrderItemToken = event.returnOrderItemToken
        brandToken = event.brandToken
        productToken = event.productToken
        productOptionToken = event.productOptionToken
        quantity = event.quantity
        currency = event.currency
        wholesalePriceMinor = event.wholesalePriceMinor
        brandName = event.brandName
        productName = event.productName
        productOptionName = event.productOptionName
        productDescription = event.productDescription
        productOptionIsDefault = event.productOptionIsDefault
        suggestedRetailPriceCents = event.suggestedRetailPriceCents
        suggestedRetailPriceCurrency = event.suggestedRetailPriceCurrency
        productImageUrl = event.productImage?.url ?: event.productImageUrl
        productOptionImageUrl = event.productOptionImage?.url ?: event.productOptionImageUrl
        sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: FlashSaleItemEvent) {
        productImage = DbLayoutImage.syncImage(
            session = session,
            currentImage = productImage,
            newImage = event.productImage,
        )
        productOptionImage = DbLayoutImage.syncImage(
            session = session,
            currentImage = productOptionImage,
            newImage = event.productOptionImage,
        )
    }

    override fun parentEntities(): List<DbFlashSale>? = listOfNotNull(flashSale)

    override fun getParentEntities(session: ReadSession): List<DbEntity> {
        if (flashSale != null) return listOf(flashSale!!)
        val resolved = session.createYawnCriteria(DbFlashSaleTable) { flashSales ->
            addEq(flashSales.token, flashSaleToken)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .uniqueResult()
            ?: throw IllegalStateException("Parent DbFlashSale $flashSaleToken not found for DbFlashSaleItem $token")
        return listOf(resolved)
    }

    override fun toWire(wireAdapter: WireAdapter): FlashSaleItem {
        return FlashSaleItem(
            token = token.id,
            productToken = productToken.id,
            productOptionToken = productOptionToken.id,
            quantity = quantity,
            brandName = brandName,
            productName = productName,
            productOptionName = productOptionName,
            productDescription = productDescription,
            suggestedRetailPrice = suggestedRetailPrice,
            productImage = productImage?.toWire(wireAdapter)
                ?: productImageUrl?.let { Image(url = it) },
            productOptionImage = productOptionImage?.toWire(wireAdapter)
                ?: productOptionImageUrl?.let { Image(url = it) },
            productOptionDisplayName = if (productOptionIsDefault) "" else productOptionName,
        )
    }
}
