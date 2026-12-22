package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.THIRD_PARTY_BILLING_ACCOUNT_NUMBER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shipping.migrations.infra.ThirdPartyBillingShippingDbMigrationConfiguration.ThirdPartyBillingMigratingEntity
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

/**
 * The table is part of shipping-migrating, but not yet used in the Shipping service.
 * The table doesn't exist in CRDB. If you are extracting this table into Shipping
 * ensure you create the table in CRDB and remove this comment.
 * Context: https://faire-wholesale.slack.com/archives/C0A3G4J4EKB/p1792093462972719
 */
@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "third_party_billing_account_numbers")
@Table(name = "third_party_billing_account_numbers")
@LoggedEntity
class DbThirdPartyBillingAccountNumber :
    DbTimestampedEntity,
    DbExposedEntity<THIRD_PARTY_BILLING_ACCOUNT_NUMBER>,
    ThirdPartyBillingMigratingEntity {

    @javax.persistence.Id
    override lateinit var id: Id<DbThirdPartyBillingAccountNumber>
        protected set

    @Column(updatable = false)
    override lateinit var token: Token<THIRD_PARTY_BILLING_ACCOUNT_NUMBER>
        protected set

    @Column(updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var shipmentCarrier: ShipmentCarrier
        protected set

    @Column(updatable = false)
    lateinit var accountNumber: String
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var accountNumberState: AccountNumberState
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    fun maybeSetAccountNumberStateUnavailable(session: WriteSession) {
        if (this.accountNumberState != AccountNumberState.AVAILABLE) {
            throw IllegalStateException("Cannot set account number state ${this.accountNumberState} -> UNAVAILABLE")
        }
        if (this.shipmentCarrier in sharedAccountNumberCarriers) return
        this.accountNumberState = AccountNumberState.UNAVAILABLE
    }

    enum class AccountNumberState {
        AVAILABLE,
        UNAVAILABLE,
    }

    companion object {
        val sharedAccountNumberCarriers = listOf(
            ShipmentCarrier.UPS,
        )
    }

    private constructor(
        shipmentCarrier: ShipmentCarrier,
        accountNumber: String,
        accountNumberState: AccountNumberState,
    ) : super() {
        id = Id.generate()
        token = Token.generate()
        this.shipmentCarrier = shipmentCarrier
        this.accountNumber = accountNumber
        this.accountNumberState = accountNumberState
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            shipmentCarrier: ShipmentCarrier,
            accountNumber: String,
            accountNumberState: AccountNumberState,
        ): DbThirdPartyBillingAccountNumber {
            return session.save(
                DbThirdPartyBillingAccountNumber(
                    shipmentCarrier = shipmentCarrier,
                    accountNumber = accountNumber,
                    accountNumberState = accountNumberState,
                ),
            )
        }
    }
}
