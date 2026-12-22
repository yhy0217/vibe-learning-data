package com.faire.shipments.backend_views

import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.address.LegacyStateOrProvince
import com.faire.core.protos.Addresses.MAX_ADDRESS1_LENGTH
import com.faire.core.protos.Addresses.MAX_ADDRESS2_LENGTH
import com.faire.core.protos.Addresses.MAX_CITY_LENGTH
import com.faire.persistence.DbEntity
import com.faire.phone.PhoneNumber
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass

@MappedSuperclass
abstract class DbMigratingShippingAddressViewBase : DbEntity {
    @Column
    var active = false
        protected set

    @Column(updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var source: Address.Source
        protected set

    @Column
    var name: String? = null
        protected set

    @Column(length = MAX_ADDRESS1_LENGTH)
    var address1: String? = null
        protected set

    @Column(length = MAX_ADDRESS2_LENGTH)
    var address2: String? = null
        protected set

    @Column(nullable = false)
    lateinit var postalCode: String
        protected set

    @Column(updatable = false, length = MAX_CITY_LENGTH)
    var city: String? = null
        protected set

    @Column
    var neighborhood: String? = null
        protected set

    @Column(updatable = true)
    @Enumerated(value = EnumType.STRING)
    var state: LegacyStateOrProvince? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var stateOrProvince: StateOrProvince? = null
        protected set

    @Column(updatable = false, nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var country: Country
        protected set

    @Column
    var phoneNumber: PhoneNumber? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var uspsType: Address.UspsType? = null
        protected set

    @Column
    var timeZone: DateTimeZone? = null
        protected set

    @Column
    var instructions: String? = null
        protected set

    @Column
    var latitude: Double? = null
        protected set

    @Column
    var longitude: Double? = null
        protected set

    @Column
    var easyPostAddressId: String? = null
        protected set

    @Column
    var h3IndexCell: FaireEncodedH3Index? = null
        protected set

    @Column
    lateinit var createdAt: DateTime
        protected set

    val isCanadian: Boolean
        get() = LegacyStateOrProvince.CANADIAN_PROVINCES.contains(state)

    val isAmerican: Boolean
        get() = LegacyStateOrProvince.US_STATES.contains(state)
}
