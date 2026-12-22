package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.THIRD_PARTY_BILLING_PROFILE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.ThirdPartyBillingProfile
import com.faire.proto.shipping.ThirdPartyBillingProfileState
import com.faire.shipments.DbThirdPartyBillingAccountNumber.AccountNumberState
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "third_party_billing_profiles")
@Table(name = "third_party_billing_profiles")
@LoggedEntity
class DbThirdPartyBillingProfile :
    DbTimestampedEntity,
    DbExposedEntity<THIRD_PARTY_BILLING_PROFILE>,
    Wireable<ThirdPartyBillingProfile> {

    @javax.persistence.Id
    override lateinit var id: Id<DbThirdPartyBillingProfile>
        protected set

    @Column(updatable = false)
    override lateinit var token: Token<THIRD_PARTY_BILLING_PROFILE>
        protected set

    @Column(updatable = false)
    lateinit var brandToken: Token<TokenType.BRAND>
        protected set

    @Column(updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var shipmentCarrier: ShipmentCarrier
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "third_party_billing_account_number_id",
        updatable = false,
    )
    lateinit var thirdPartyBillingAccountNumber: DbThirdPartyBillingAccountNumber
        protected set

    @Column
    lateinit var brandAccountNumber: String
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: ThirdPartyBillingProfileState
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    fun setState(session: WriteSession, newState: ThirdPartyBillingProfileState) {
        if (this.state == ThirdPartyBillingProfileState.DELETED) {
            throw IllegalStateException("Cannot change state of deleted profile [${this.token}]")
        }

        this.state = newState
    }

    fun delete(session: WriteSession, deletedAt: DateTime) {
        this.state = ThirdPartyBillingProfileState.DELETED
        this.deletedAt = deletedAt
    }

    companion object {
        val thirdPartyBillingProfileComparator = compareBy<DbThirdPartyBillingProfile> { profile ->
            when (profile.shipmentCarrier) {
                ShipmentCarrier.UPS -> 1
                ShipmentCarrier.FEDEX -> 2
                ShipmentCarrier.UPS_DAP,
                ShipmentCarrier.UPS_SUREPOST,
                ShipmentCarrier.CANADA_POST,
                ShipmentCarrier.DHL_ECOMMERCE,
                ShipmentCarrier.DHL_EXPRESS,
                ShipmentCarrier.PUROLATOR,
                ShipmentCarrier.USPS,
                ShipmentCarrier.POSTNL,
                ShipmentCarrier.CANPAR,
                ShipmentCarrier.INTERLINK_EXPRESS,
                ShipmentCarrier.GSO,
                ShipmentCarrier.ROYAL_MAIL,
                ShipmentCarrier.DPD,
                ShipmentCarrier.DPDUK,
                ShipmentCarrier.PARCELFORCE,
                ShipmentCarrier.AUSTRALIA_POST,
                ShipmentCarrier.EVRI,
                ShipmentCarrier.LA_POSTE,
                ShipmentCarrier.SENDLE,
                ShipmentCarrier.ONTRAC,
                ShipmentCarrier.VEHO,
                ShipmentCarrier.BETTER_TRUCKS,
                ShipmentCarrier.AMAZON_SHIPPING,
                ShipmentCarrier.ACCURATE,
                ShipmentCarrier.APC,
                ShipmentCarrier.ASENDIA_USA,
                ShipmentCarrier.BLUESTREAK,
                ShipmentCarrier.CHRONOPOST,
                ShipmentCarrier.COURIER_EXPRESS,
                ShipmentCarrier.COURIERS_PLEASE,
                ShipmentCarrier.CS_LOGISTICS,
                ShipmentCarrier.DAI_POST,
                ShipmentCarrier.DEUTSCHE_POST,
                ShipmentCarrier.DEUTSCHE_POST_UK,
                ShipmentCarrier.DHL_PAKET,
                ShipmentCarrier.ESTAFETA,
                ShipmentCarrier.FIRST_CHOICE,
                ShipmentCarrier.GIO,
                ShipmentCarrier.HAILIFY,
                ShipmentCarrier.JET,
                ShipmentCarrier.JITSU,
                ShipmentCarrier.LASER_SHIP,
                ShipmentCarrier.LOOMIS_EXPRESS,
                ShipmentCarrier.LSO,
                ShipmentCarrier.OPTIMA,
                ShipmentCarrier.OSM_WORLDWIDE,
                ShipmentCarrier.PARCLL,
                ShipmentCarrier.PASSPORT_GLOBAL,
                ShipmentCarrier.QUICK,
                ShipmentCarrier.ROVER,
                ShipmentCarrier.SF_EXPRESS,
                ShipmentCarrier.SMART_KARGO,
                ShipmentCarrier.SONIC,
                ShipmentCarrier.SPEE_DEE,
                ShipmentCarrier.TCC,
                ShipmentCarrier.TFORCE,
                ShipmentCarrier.UDS,
                ShipmentCarrier.UNIUNI,
                ShipmentCarrier.YANWEN,
                ShipmentCarrier.AAA_COOPER,
                ShipmentCarrier.ABF_FREIGHT,
                ShipmentCarrier.A_DUIE_PYLE,
                ShipmentCarrier.AVERITT,
                ShipmentCarrier.DAYLIGHT_TRANSPORT,
                ShipmentCarrier.DAYTON_FREIGHT,
                ShipmentCarrier.ESTES_EXPRESS,
                ShipmentCarrier.OLD_DOMINION,
                ShipmentCarrier.PITT_OHIO,
                ShipmentCarrier.R_L_CARRIERS,
                ShipmentCarrier.ROADRUNNER,
                ShipmentCarrier.SAIA,
                ShipmentCarrier.SOUTHEASTERN_FREIGHT_LINES,
                ShipmentCarrier.TFORCE_FREIGHT,
                ShipmentCarrier.XPO,
                -> Int.MAX_VALUE
            }
        }
    }

    override fun toWire(wireAdapter: WireAdapter): ThirdPartyBillingProfile {
        return ThirdPartyBillingProfile(
            token = this.token.id,
            brandToken = this.brandToken.id,
            thirdPartyBillingProfileToken = this.token.id,
            thirdPartyBillingAccountNumber = this.thirdPartyBillingAccountNumber.accountNumber,
            carrier = this.shipmentCarrier.name,
            brandAccountNumber = brandAccountNumber,
            thirdPartyBillingProfileState = this.state,
        )
    }

    private constructor(
        brandToken: Token<TokenType.BRAND>,
        shipmentCarrier: ShipmentCarrier,
        brandAccountNumber: String,
        thirdPartyBillingAccountNumber: DbThirdPartyBillingAccountNumber,
    ) : super() {
        id = Id.generate()
        token = Token.generate()
        this.brandToken = brandToken
        this.shipmentCarrier = shipmentCarrier
        this.brandAccountNumber = brandAccountNumber
        this.thirdPartyBillingAccountNumber = thirdPartyBillingAccountNumber
        state = ThirdPartyBillingProfileState.INACTIVE
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<TokenType.BRAND>,
            shipmentCarrier: ShipmentCarrier,
            brandAccountNumber: String,
            thirdPartyBillingAccountNumber: String? = null,
        ): DbThirdPartyBillingProfile {
            verifyNoCarrierProfileForBrand(
                session = session,
                brandToken = brandToken,
                shipmentCarrier = shipmentCarrier,
            )

            val dbThirdPartyBillingAccountNumber = if (thirdPartyBillingAccountNumber != null) {
                validateAndGetThirdPartyBillingAccountNumber(
                    session = session,
                    shipmentCarrier = shipmentCarrier,
                    thirdPartyBillingAccountNumber = thirdPartyBillingAccountNumber,
                )
            } else {
                getAvailableThirdPartyBillingAccountNumber(
                    session = session,
                    shipmentCarrier = shipmentCarrier,
                )
            }

            val dbThirdPartyBillingProfile = DbThirdPartyBillingProfile(
                brandToken = brandToken,
                shipmentCarrier = shipmentCarrier,
                brandAccountNumber = brandAccountNumber,
                thirdPartyBillingAccountNumber = dbThirdPartyBillingAccountNumber,
            )
            if (thirdPartyBillingAccountNumber == null) {
                dbThirdPartyBillingAccountNumber.maybeSetAccountNumberStateUnavailable(session)
            }
            session.update(dbThirdPartyBillingAccountNumber)
            return session.save(dbThirdPartyBillingProfile)
        }

        private fun validateAndGetThirdPartyBillingAccountNumber(
            session: WriteSession,
            shipmentCarrier: ShipmentCarrier,
            thirdPartyBillingAccountNumber: String,
        ): DbThirdPartyBillingAccountNumber {
            val dbThirdPartyBillingAccountNumber =
                ThirdPartyBillingAccountNumberQueries.findByCarrierAndAccountNumber(
                    session = session,
                    shipmentCarrier = shipmentCarrier,
                    accountNumber = thirdPartyBillingAccountNumber,

                )
            if (dbThirdPartyBillingAccountNumber == null) {
                throw NoMatchingThirdPartyBillingAccountNumberException(
                    "No third party billing account number record found for " +
                        "accountNumber [$thirdPartyBillingAccountNumber] and shipmentCarrier [$shipmentCarrier]",
                )
            } else if (dbThirdPartyBillingAccountNumber.accountNumberState == AccountNumberState.AVAILABLE) {
                throw NoMatchingThirdPartyBillingAccountNumberException(
                    "Illegal state: AVAILABLE for third party billing account number $thirdPartyBillingAccountNumber" +
                        "manual assignment only allowed for multi-brand users with existing third party billing account number",
                )
            }
            return dbThirdPartyBillingAccountNumber
        }

        private fun getAvailableThirdPartyBillingAccountNumber(
            session: WriteSession,
            shipmentCarrier: ShipmentCarrier,
        ): DbThirdPartyBillingAccountNumber {
            val dbThirdPartyBillingAccountNumber =
                ThirdPartyBillingAccountNumberQueries.findAvailableAccountNumberByCarrier(
                    session = session,
                    shipmentCarrier = shipmentCarrier,
                )
            if (dbThirdPartyBillingAccountNumber == null) {
                throw IllegalStateException("No available third party billing account number for carrier $shipmentCarrier")
            }
            return dbThirdPartyBillingAccountNumber
        }

        private fun verifyNoCarrierProfileForBrand(
            session: WriteSession,
            brandToken: Token<TokenType.BRAND>,
            shipmentCarrier: ShipmentCarrier,
        ) {
            val dbThirdPartyBillingProfiles =
                ThirdPartyBillingProfileQueries.findActiveAndInactiveProfilesByBrandTokenAndCarrier(
                    session = session,
                    brandToken = brandToken,
                    shipmentCarrier = shipmentCarrier,
                )
            if (dbThirdPartyBillingProfiles.isNotEmpty()) {
                throw BrandCarrierProfileAlreadyExistsException(
                    "Brand [$brandToken] already has a profile for carrier [$shipmentCarrier]",
                )
            }
        }

        companion object {
            class BrandCarrierProfileAlreadyExistsException(message: String?) : IllegalStateException(message)
            class NoMatchingThirdPartyBillingAccountNumberException(message: String?) : IllegalStateException(message)
        }
    }
}
