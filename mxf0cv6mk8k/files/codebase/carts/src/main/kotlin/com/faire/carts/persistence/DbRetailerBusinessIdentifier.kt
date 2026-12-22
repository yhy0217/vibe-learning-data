package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.idv.BusinessIdentifier
import com.faire.proto.idv.BusinessIdentifier.ValidationStatusEnum.IdentifierValidationStatus
import com.faire.retailers.BusinessIdentifierEvent
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

@Embeddable
internal data class RetailerBusinessIdentifierId(
    @Column(name = "retailer_token", updatable = false, nullable = false)
    var retailerToken: Token<RETAILER>,

    @Column(updatable = false, nullable = false)
    @Enumerated(EnumType.STRING)
    var identifierType: BusinessIdentifier.IdentifierType,

    @Transient
    override var id: Id<DbRetailerBusinessIdentifier> = Id.of(0),
) : CompositeId<DbRetailerBusinessIdentifier>

@YawnEntity
@Entity
@Immutable
@Table(name = "retailer_business_identifiers")
internal class DbRetailerBusinessIdentifier :
    DbEntity,
    DbCompositeKeyEntity<RetailerBusinessIdentifierId, DbRetailerBusinessIdentifier> {
    @EmbeddedId
    override lateinit var cid: RetailerBusinessIdentifierId
        protected set

    @Column
    var identifierValue: String? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: BusinessIdentifier.IdentifierState

    @Column(name = "vat_validation_status")
    @Enumerated(EnumType.STRING)
    var vatValidationStatus: IdentifierValidationStatus? = null

    @Column(name = "vies_validation_status")
    @Enumerated(EnumType.STRING)
    var viesValidationStatus: IdentifierValidationStatus? = null

    fun toBusinessIdentifier(): BusinessIdentifier {
        return BusinessIdentifier(
            identifierType = cid.identifierType,
            identifierValue = if (state == BusinessIdentifier.IdentifierState.VALID) identifierValue else null,
            state = state,
            vatValidationStatus = if (state == BusinessIdentifier.IdentifierState.VALID) vatValidationStatus else null,
            viesValidationStatus = if (state == BusinessIdentifier.IdentifierState.VALID) viesValidationStatus else null,
        )
    }

    internal object Factory {
        fun insert(
            session: WriteSession,
            retailerToken: Token<RETAILER>,
            event: BusinessIdentifierEvent,
        ): DbRetailerBusinessIdentifier {
            val dbRetailerBusinessIdentifier = DbRetailerBusinessIdentifier()
            dbRetailerBusinessIdentifier.cid = RetailerBusinessIdentifierId(retailerToken, event.type)
            dbRetailerBusinessIdentifier.identifierValue = event.value
            dbRetailerBusinessIdentifier.state = event.state
            dbRetailerBusinessIdentifier.vatValidationStatus = event.vatValidationStatus
            dbRetailerBusinessIdentifier.viesValidationStatus = event.viesValidationStatus
            session.save(dbRetailerBusinessIdentifier)
            return dbRetailerBusinessIdentifier
        }
    }
}
