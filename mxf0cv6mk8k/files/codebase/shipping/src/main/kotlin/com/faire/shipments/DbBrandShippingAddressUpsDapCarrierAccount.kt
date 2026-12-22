package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ADDRESS_UPS_DAP_CARRIER_ACCOUNT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.api.BrandShippingAddressUpsDapCarrierAccount
import com.faire.proto.shipping.api.UpsDapTermsState
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.BrandOrRetailerTokenedMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "brand_shipping_address_ups_dap_carrier_account")
@Table(name = "brand_shipping_address_ups_dap_carrier_account")
@LoggedEntity
class DbBrandShippingAddressUpsDapCarrierAccount :
    DbTimestampedEntity,
    Wireable<BrandShippingAddressUpsDapCarrierAccount>,
    BrandOrRetailerTokenedMigratingEntity {
    private constructor(
        brandToken: Token<BRAND>,
        addressToken: Token<ADDRESS>,
        carrierAccountId: String,
        accountNumber: String?,
        termsState: UpsDapTermsState,
    ) : super() {
        this.id = Id.generate()
        this.brandToken = brandToken
        this.addressToken = addressToken
        this.carrierAccountId = carrierAccountId
        this.accountNumber = accountNumber
        this.termsState = termsState
        this.token = Token.generate()
    }

    override fun ownerToken(): Token<*> = brandToken

    @javax.persistence.Id
    override lateinit var id: Id<DbBrandShippingAddressUpsDapCarrierAccount>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set(value) {
            field = value
            sourceVersion = value + 1
        }

    @Column
    var sourceVersion: Long = 0
        protected set

    @Column
    var token: Token<BRAND_SHIPPING_ADDRESS_UPS_DAP_CARRIER_ACCOUNT>? = null
        internal set

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    lateinit var addressToken: Token<ADDRESS>
        protected set

    @Column(nullable = false)
    lateinit var carrierAccountId: String
        protected set

    @Column
    var accountNumber: String? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var termsState: UpsDapTermsState
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    fun acceptTerms() {
        this.termsState = UpsDapTermsState.ACCEPTED
    }

    fun declineTerms() {
        this.termsState = UpsDapTermsState.DECLINED
    }

    override fun toWire(wireAdapter: WireAdapter): BrandShippingAddressUpsDapCarrierAccount {
        return BrandShippingAddressUpsDapCarrierAccount(
            brandToken = this.brandToken.id,
            addressToken = this.addressToken.id,
            carrierAccountId = this.carrierAccountId,
            termsState = this.termsState,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            addressToken: Token<ADDRESS>,
            carrierAccountId: String,
            accountNumber: String? = null,
            termsState: UpsDapTermsState = UpsDapTermsState.PENDING,
        ): DbBrandShippingAddressUpsDapCarrierAccount {
            return session.save(
                DbBrandShippingAddressUpsDapCarrierAccount(
                    brandToken = brandToken,
                    addressToken = addressToken,
                    carrierAccountId = carrierAccountId,
                    accountNumber = accountNumber,
                    termsState = termsState,
                ),
            )
        }
    }
}
