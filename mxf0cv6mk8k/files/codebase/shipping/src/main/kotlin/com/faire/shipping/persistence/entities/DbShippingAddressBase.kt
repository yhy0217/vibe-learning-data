package com.faire.shipping.persistence.entities

import com.faire.address.AddressEvent
import com.faire.address.Country
import com.faire.address.FaireEncodedH3Index
import com.faire.address.LegacyStateOrProvince
import com.faire.persistence.DbEntity
import com.faire.phone.PhoneNumber
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince
import org.joda.time.DateTimeZone
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by every entity mapped to the `addresses` table.
 *
 * `id`, `token`, `version` and `source_version` are deliberately excluded. The first two are mapped differently by each
 * subclass: shipping's CockroachDB copy is keyed on `token` and carries `source_version`, while the monolith's MySQL
 * table is keyed on an auto-increment `id` and has no `source_version` column at all. `version` stays on the concrete
 * entities because `EntityClassMustHaveVersionOrBeImmutable` only inspects a class's own declarations.
 */
@MappedSuperclass
abstract class DbShippingAddressBase : DbEntity {
    @Column
    var active: Boolean = true
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var source: Address.Source
        protected set

    @Column
    var name: String? = null
        protected set

    @Column
    var address1: String? = null
        protected set

    @Column
    var address2: String? = null
        protected set

    @Column(nullable = false)
    lateinit var postalCode: String
        protected set

    @Column
    var city: String? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var stateOrProvince: StateOrProvince? = null
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var country: Country
        protected set

    @Column
    var instructions: String? = null
        protected set

    @Column
    var neighborhood: String? = null
        protected set

    @Column
    var latitude: Double? = null
        protected set

    @Column
    var longitude: Double? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var uspsType: Address.UspsType? = null
        protected set

    @Column
    var phoneNumber: PhoneNumber? = null
        protected set

    /** Legacy free-form NAM-only state, distinct from [stateOrProvince]. */
    @Column
    @Enumerated(value = EnumType.STRING)
    var state: LegacyStateOrProvince? = null
        protected set

    @Column
    var timeZone: DateTimeZone? = null
        protected set

    @Column
    var easyPostAddressId: String? = null
        protected set

    @Column
    var h3IndexCell: FaireEncodedH3Index? = null
        protected set

    internal fun applyAddressFields(event: AddressEvent) {
        active = event.active
        source = event.source
        name = event.name
        address1 = event.address1
        address2 = event.address2
        postalCode = event.postalCode
        city = event.city
        stateOrProvince = event.stateOrProvince
        country = event.country
        instructions = event.instructions
        neighborhood = event.neighborhood
        latitude = event.latitude
        longitude = event.longitude
        uspsType = event.uspsType
        phoneNumber = event.phoneNumber
        state = event.state
        timeZone = event.timeZone?.let { DateTimeZone.forID(it) }
        easyPostAddressId = event.easyPostAddressId
        h3IndexCell = event.h3IndexCell?.let { FaireEncodedH3Index(it) }
    }
}
