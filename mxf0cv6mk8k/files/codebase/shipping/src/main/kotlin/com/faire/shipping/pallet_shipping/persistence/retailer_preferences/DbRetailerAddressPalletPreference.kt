package com.faire.shipping.pallet_shipping.persistence.retailer_preferences

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_ADDRESS_PALLET_PREFERENCE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.RetailerPalletPreference
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * A retailer's answer to whether one of their shipping addresses can receive pallet freight.
 * One row per address; no row means the retailer has never answered for that address.
 * Lives in Shipping's CockroachDB only; it is not replicated from the monolith.
 *
 * [updatedByUserToken] is the retailer user who last saved the answer; null when it was written
 * outside a user session (support tooling, backfills).
 */
@YawnEntity
@Entity
@Table(name = "retailer_address_pallet_preferences")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbRetailerAddressPalletPreference :
    DbTimestampedEntity,
    DbExposedEntity<RETAILER_ADDRESS_PALLET_PREFERENCE> {
    private constructor(
        retailerToken: Token<RETAILER>,
        addressToken: Token<ADDRESS>,
        palletPreference: RetailerPalletPreference,
        updatedByUserToken: Token<USER>?,
    ) : super() {
        this.token = Token.generate()
        this.retailerToken = retailerToken
        this.addressToken = addressToken
        this.palletPreference = palletPreference
        this.updatedByUserToken = updatedByUserToken
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER_ADDRESS_PALLET_PREFERENCE>
        protected set

    @get:Transient
    override val id: Id<DbRetailerAddressPalletPreference>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<RETAILER>
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var addressToken: Token<ADDRESS>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var palletPreference: RetailerPalletPreference
        protected set

    @Column
    var updatedByUserToken: Token<USER>? = null
        protected set

    fun update(
        session: WriteSession,
        palletPreference: RetailerPalletPreference,
        updatedByUserToken: Token<USER>?,
    ): DbRetailerAddressPalletPreference {
        this.palletPreference = palletPreference
        this.updatedByUserToken = updatedByUserToken
        return session.update(this)
    }

    object Factory {
        fun create(
            session: WriteSession,
            retailerToken: Token<RETAILER>,
            addressToken: Token<ADDRESS>,
            palletPreference: RetailerPalletPreference,
            updatedByUserToken: Token<USER>?,
        ): DbRetailerAddressPalletPreference {
            return session.save(
                DbRetailerAddressPalletPreference(
                    retailerToken = retailerToken,
                    addressToken = addressToken,
                    palletPreference = palletPreference,
                    updatedByUserToken = updatedByUserToken,
                ),
            )
        }
    }
}
