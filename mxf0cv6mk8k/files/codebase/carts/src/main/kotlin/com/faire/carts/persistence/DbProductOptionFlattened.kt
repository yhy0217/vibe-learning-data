package com.faire.carts.persistence

import com.faire.carts.v2.CartProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.BatchSize
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_options_flattened")
@IdClass(DbProductOptionFlattened.PrimaryKey::class)
@BatchSize(size = 100)
internal class DbProductOptionFlattened : DbExposedEntity<PRODUCT_OPTION> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductOptionFlattened> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT_OPTION>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Transient
    override val id: Id<DbProductOptionFlattened> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    @SerializeAsJson
    var cartProductOptionFlattened: CartProductOption? = null

    @Column
    lateinit var availableUnits: InventoryQuantity

    private constructor(
        token: Token<PRODUCT_OPTION>,
        availableUnits: InventoryQuantity,
        cartProductOptionFlattened: CartProductOption?,
    ) {
        this.token = token
        this.availableUnits = availableUnits
        this.cartProductOptionFlattened = cartProductOptionFlattened
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            productOptionFlattened: CartProductOption,
        ): DbProductOptionFlattened = session.save(
            DbProductOptionFlattened(
                token = productOptionToken,
                availableUnits = InventoryQuantity.Untracked,
                cartProductOptionFlattened = productOptionFlattened,
            ),
        )

        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            availableUnits: InventoryQuantity,
        ): DbProductOptionFlattened = session.save(
            DbProductOptionFlattened(
                token = productOptionToken,
                availableUnits = availableUnits,
                cartProductOptionFlattened = null,
            ),
        )
    }
}
