package com.faire.shipping.pickups

import com.faire.common.Token
import com.faire.common.TokenType.PICKUP_SUPPORTED_POSTAL_CODE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.ShipmentCarrier
import com.faire.yawn.YawnEntity
import java.util.Locale
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity(name = "test_pickup_supported_postal_codes")
@Table(name = "pickup_supported_postal_codes")
@TagProductArea(ProductArea.SHIPPING)
class DbTestPickupSupportedPostalCode internal constructor() : DbEntity {
    @Transient
    override val id: Id<DbTestPickupSupportedPostalCode> = Id.of(0)

    @javax.persistence.Id
    @Column(length = 32, updatable = false, nullable = false)
    private lateinit var token: Token<PICKUP_SUPPORTED_POSTAL_CODE>

    @Column
    @Enumerated(EnumType.STRING)
    private lateinit var provider: ShipmentCarrier

    @Column
    private lateinit var postalCode: String

    companion object {
        fun create(
            session: WriteSession,
            provider: ShipmentCarrier,
            postalCode: String,
        ): DbTestPickupSupportedPostalCode {
            val dbTestPickupSupportedPostalCode = DbTestPickupSupportedPostalCode()
            dbTestPickupSupportedPostalCode.token = Token.generate()
            dbTestPickupSupportedPostalCode.provider = provider
            dbTestPickupSupportedPostalCode.postalCode =
                postalCode.filter { it.isLetterOrDigit() }.uppercase(Locale.US)
            session.save(dbTestPickupSupportedPostalCode)
            return dbTestPickupSupportedPostalCode
        }
    }
}
