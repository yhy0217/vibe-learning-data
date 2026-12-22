package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "item_customizations")
@IdClass(DbItemCustomization.PrimaryKey::class)
internal class DbItemCustomization :
    DbEntity,
    DbExposedEntity<ITEM_CUSTOMIZATION>,
    Wireable<ItemCustomization> {

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbItemCustomization> {
        @Column(name = "token")
        private lateinit var token: Token<ITEM_CUSTOMIZATION>
    }

    @javax.persistence.Id
    override lateinit var token: Token<ITEM_CUSTOMIZATION>

    @Transient
    override val id: Id<DbItemCustomization> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_item_token")
    var cartItem: DbCartItem? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token")
    var cart: DbCart? = null

    @Column(name = "cart_item_token", updatable = false, insertable = false)
    var cartItemToken: Token<CART_ITEM>? = null
        protected set

    @Column(name = "product_customization_token")
    lateinit var productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>

    @Column(name = "product_customization_content_hash")
    var productCustomizationContentHash: String? = null

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var type: CustomizationType

    @Column
    var additionalChargeAmountCents: Long = 0

    @Column(nullable = false)
    lateinit var value: String

    @Column(nullable = false)
    lateinit var currency: CurrencyUnit

    @Column(name = "file_token")
    var fileToken: Token<IMAGE>? = null

    @Column(name = "allowed_value_token")
    var allowedValueToken: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>? = null

    override fun toWire(wireAdapter: WireAdapter): ItemCustomization {
        return ItemCustomization(
            token = token.id,
            productCustomizationToken = productCustomizationToken.id,
            type = type,
            value_ = value,
            additionalChargeCents = additionalChargeAmountCents,
            additionalCharge = moneyOf(additionalChargeAmountCents, currency),
            fileToken = fileToken?.id,
            allowedValueToken = allowedValueToken?.id,
        )
    }
}
