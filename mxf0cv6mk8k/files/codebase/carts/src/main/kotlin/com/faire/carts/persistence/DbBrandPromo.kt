package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.brand.promos.BrandPromoEvent
import com.faire.brand.promos.resolvedCountries
import com.faire.brand.promos.resolvedCountryGroups
import com.faire.brand.promos.resolvedCurrency
import com.faire.brand.promos.resolvedDiscountAmounts
import com.faire.brand.promos.resolvedFreeShipping
import com.faire.brand.promos.resolvedMinimumCents
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.TokenType.PRODUCT
import com.faire.core.money.moneyOf
import com.faire.core.protos.BrandPromoWireable
import com.faire.core.protos.CountriesAvailableIn
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "brand_promos")
@IdClass(DbBrandPromo.PrimaryKey::class)
internal class DbBrandPromo : DbEntity, BrandPromoWireable {
    @Transient
    override val id: Id<DbBrandPromo> = Id.of(0)

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandPromo> {
        @Column
        private lateinit var token: Token<BRAND_PROMO>
    }

    @javax.persistence.Id
    override lateinit var token: Token<BRAND_PROMO>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "brand_promo_collection_token",
        referencedColumnName = "token",
    )
    override lateinit var brandPromoCollection: DbBrandPromoCollection

    @Column
    override var productToken: Token<PRODUCT>? = null
        protected set

    @Column
    lateinit var currency: CurrencyUnit
        protected set

    @Column
    override var freeShipping: Boolean = false
        protected set

    @Column
    protected var discountCents: Long? = null

    override val discountAmount: FaireMoney?
        get() = discountCents?.let { moneyOf(it, currency) }

    @Column
    override var discountBps: Long? = null
        protected set

    @Column
    override var minimumCents: Long = 0
        protected set

    override val minimumAmount: FaireMoney
        get() = moneyOf(minimumCents, currency)

    @Column(name = "countries_available_in")
    @SerializeAsJson
    override var countriesAvailableIn: CountriesAvailableIn = CountriesAvailableIn(setOf())

    val countries: Set<Country>
        get() = countriesAvailableIn.countries

    @Column(name = "country_groups_available_in")
    @SerializeAsJson
    private var countryGroupsAvailableIn: CountryGroupsAvailableIn = CountryGroupsAvailableIn(setOf())

    val countryGroups: Set<CountryGroup>
        get() = countryGroupsAvailableIn.countryGroups

    override val geoConstraintsAvailableIn: List<GeoConstraint>
        get() = GeoConstraints.of(countries = countries, countryGroups = countryGroups)

    @Column(nullable = true)
    var orderIndex: Int? = null

    @OneToMany(fetch = FetchType.EAGER)
    @JoinColumn(name = "brand_promo_token", referencedColumnName = "token", updatable = false)
    override var discountAmounts = mutableListOf<DbBrandPromoDiscountAmount>()
        protected set

    fun sync(event: BrandPromoEvent) {
        token = event.token
        productToken = event.productToken
        freeShipping = event.resolvedFreeShipping
        discountCents = event.discountCents
        minimumCents = event.resolvedMinimumCents
        currency = event.resolvedCurrency
        discountBps = event.discountBps
        countriesAvailableIn = CountriesAvailableIn(event.resolvedCountries)
        countryGroupsAvailableIn = CountryGroupsAvailableIn(event.resolvedCountryGroups)
        orderIndex = event.orderIndex
    }

    fun syncChildEntities(session: WriteSession, event: BrandPromoEvent) {
        val discountAmountsToSave = mutableSetOf<DbBrandPromoDiscountAmount>()

        for (existingAmount in discountAmounts) {
            val matchedAmount = event.resolvedDiscountAmounts
                .singleOrNull { it.discountAmount.currency == existingAmount.discountAmount.currency }
            if (matchedAmount != null) {
                existingAmount.sync(matchedAmount)
                discountAmountsToSave.add(existingAmount)
            } else {
                session.delete(existingAmount)
                session.flush()
            }
        }

        for (newAmount in event.resolvedDiscountAmounts) {
            if (discountAmounts.firstOrNull { it.discountAmount.currency == newAmount.discountAmount.currency } == null) {
                discountAmountsToSave.add(
                    DbBrandPromoDiscountAmount.Factory.insert(
                        session,
                        dbBrandPromo = this,
                        discountAmount = newAmount.discountAmount,
                    ),
                )
            }
        }

        discountAmounts.clear()
        discountAmounts.addAll(discountAmountsToSave)
    }

    data class CountryGroupsAvailableIn(
        val countryGroups: Set<CountryGroup> = setOf(),
    )
}
