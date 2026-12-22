package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.persistence.DbTimestampedEntity
import com.faire.shipments.TrackedDataShippingRate.AddressSource
import com.faire.shipments.TrackedDataShippingRate.ServiceChoice
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by every entity mapped to the `tracked_data_shipping_rates` table.
 *
 * `id`, `token`, `version` and `source_version` are deliberately excluded. The first two are mapped differently by each
 * subclass: shipping's CockroachDB copy is keyed on `token` and carries `source_version`, while the MySQL table is
 * keyed on an auto-increment `id` and has no `source_version` column at all. `version` stays on the concrete
 * entities because `EntityClassMustHaveVersionOrBeImmutable` only inspects a class's own declarations.
 */
@MappedSuperclass
abstract class DbTrackedDataShippingRateBase : DbTimestampedEntity() {
    @Column(nullable = false)
    lateinit var brandOrderToken: Token<BRAND_ORDER>
        protected set

    @Column(nullable = false)
    lateinit var shipmentToken: Token<SHIPMENT>
        protected set

    @Column(nullable = false)
    lateinit var shipFromAddressToken: Token<ADDRESS>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var shipFromAddressSource: AddressSource = AddressSource.ADDRESS_SOURCE_UNKNOWN
        protected set

    @Column
    var rateCostCents: Long? = null
        protected set

    @Column
    var rateCurrency: CurrencyUnit? = null
        protected set

    @Column
    var listRateCostCents: Long? = null
        protected set

    @Column
    var listRateCurrency: CurrencyUnit? = null
        protected set

    @Column
    var retailRateCostCents: Long? = null
        protected set

    @Column
    var retailRateCurrency: CurrencyUnit? = null
        protected set

    @Column
    var faireRateCostCents: Long? = null
        protected set

    @Column
    var faireRateCurrency: CurrencyUnit? = null
        protected set

    @Column
    var uninflatedRateCostCents: Long? = null
        protected set

    @Column
    var uninflatedRateCurrency: CurrencyUnit? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var carrier: ShipmentCarrier
        protected set

    @Column
    lateinit var service: String
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var brandCarrier: ShipmentCarrier
        protected set

    @Column
    var brandService: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var serviceChoice: ServiceChoice = ServiceChoice.SERVICE_CHOICE_UNKNOWN
        protected set

    protected fun applyTrackedDataShippingRateFields(event: TrackedDataShippingRateEvent) {
        brandOrderToken = event.brandOrderToken
        shipmentToken = event.shipmentToken
        shipFromAddressToken = event.shipFromAddressToken
        shipFromAddressSource = event.shipFromAddressSource
        rateCostCents = event.rateCostCents
        rateCurrency = event.rateCurrency
        listRateCostCents = event.listRateCostCents
        listRateCurrency = event.listRateCurrency
        retailRateCostCents = event.retailRateCostCents
        retailRateCurrency = event.retailRateCurrency
        faireRateCostCents = event.faireRateCostCents
        faireRateCurrency = event.faireRateCurrency
        uninflatedRateCostCents = event.uninflatedRateCostCents
        uninflatedRateCurrency = event.uninflatedRateCurrency
        carrier = event.carrier
        service = event.service
        brandCarrier = event.brandCarrier
        brandService = event.brandService
        serviceChoice = event.serviceChoice
    }
}
