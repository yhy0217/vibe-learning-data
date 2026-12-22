package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.PICKUP_SUPPORTED_POSTAL_CODE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import java.util.Locale
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Immutable
@Entity(name = "pickup_supported_postal_codes")
@Table(name = "pickup_supported_postal_codes")
@TagProductArea(ProductArea.SHIPPING)
class DbPickupSupportedPostalCode :
    DbExposedEntity<PICKUP_SUPPORTED_POSTAL_CODE> {
    @Transient
    override val id: Id<DbPickupSupportedPostalCode> = Id.of(0)

    @javax.persistence.Id
    @Column(length = 32, updatable = false, nullable = false)
    override lateinit var token: Token<PICKUP_SUPPORTED_POSTAL_CODE>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    private lateinit var provider: ShipmentCarrier

    @Column
    private lateinit var postalCode: String

    @Column
    private var supported = true

    companion object {
        fun isPickupSupported(session: ReadSession, provider: ShipmentCarrier, postalCode: String): Boolean {
            val normalizedCode = postalCode.filter { it.isLetterOrDigit() }.uppercase(Locale.US)
            return if (normalizedCode.length > 5) {
                // For Canada, we can fallback to the first 4 characters if we miss on all 6.
                val results = session.createYawnCriteria(DbPickupSupportedPostalCodeTable) { postalCodes ->
                    addEq(postalCodes.provider, provider)
                    addIn(postalCodes.postalCode, normalizedCode, normalizedCode.take(4))
                }.list()
                results.maxByOrNull { it.postalCode.length }?.supported ?: false
            } else {
                return session.createYawnProjectedCriteria(DbPickupSupportedPostalCodeTable) { postalCodes ->
                    addEq(postalCodes.provider, provider)
                    addEq(postalCodes.postalCode, normalizedCode)
                    project(postalCodes.supported)
                }.uniqueResult() ?: false
            }
        }
    }
}
