package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_PACKAGE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandShippingPackage
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.proto.measurements.Weight
import com.faire.shipments.BrandShippingPackageEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "brand_shipping_packages")
@IdClass(DbBrandShippingPackage.PrimaryKey::class)
internal class DbBrandShippingPackage :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_SHIPPING_PACKAGE>,
    DbReplicatedEntity<BrandShippingPackageEvent>,
    Wireable<BrandShippingPackage> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandShippingPackage> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_SHIPPING_PACKAGE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_SHIPPING_PACKAGE>

    @Transient
    override val id: Id<DbBrandShippingPackage> = Id.of(0)

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var massUnit: MassUnit

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var distanceUnit: DistanceUnit

    @Column(nullable = false)
    var containerWeight: Double = 0.0

    @Column
    var packagingWeight: Double? = null

    @Column
    var length: Double? = null

    @Column
    var width: Double? = null

    @Column
    var height: Double? = null

    @Column
    var deletedAt: DateTime? = null

    @Column
    var isDefault: Boolean = false

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Version
    var version: Long = 0

    @Column
    override lateinit var createdAt: DateTime

    override fun initialize(session: WriteSession, event: BrandShippingPackageEvent) = Unit

    override fun sync(event: BrandShippingPackageEvent) {
        token = event.token
        brandToken = event.brandToken
        massUnit = event.containerMeasurements.massUnit!!
        distanceUnit = event.containerMeasurements.distanceUnit!!
        containerWeight = event.containerMeasurements.weight!!
        packagingWeight = event.packagingWeight?.weightValue
        length = event.containerMeasurements.length
        width = event.containerMeasurements.width
        height = event.containerMeasurements.height
        isDefault = event.isDefault
        deletedAt = event.deletedAt
        sourceVersion = event.version
        createdAt = event.createdAt
        updatedAt = event.updatedAt
    }

    override fun toWire(wireAdapter: WireAdapter): BrandShippingPackage {
        return BrandShippingPackage(
            token = token.id,
            containerMeasurements = Measurements(
                massUnit = massUnit,
                weight = containerWeight,
                distanceUnit = distanceUnit,
                length = length,
                width = width,
                height = height,
            ),
            packagingWeight = packagingWeight?.let { Weight(it, massUnit) },
            isDefault = isDefault,
        )
    }
}
