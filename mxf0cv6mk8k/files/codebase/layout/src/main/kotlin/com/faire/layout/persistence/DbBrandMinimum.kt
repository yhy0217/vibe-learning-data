package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.address.toRetailerRegion
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.nullIfBlank
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.protos.getCountry
import com.faire.core.protos.getCountryGroup
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Brand
import com.faire.proto.data.CountryGroup
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.geo.RetailerRegion
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_minimums")
internal class DbBrandMinimum :
    DbEntity,
    Wireable<Brand.Minimum>,
    DbCompositeKeyEntity<DbBrandMinimum.BrandMinimumId, DbBrandMinimum> {
    @Embeddable
    data class BrandMinimumId(
        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,

        @Column(name = "country_string")
        var countryString: String,
    ) : CompositeId<DbBrandMinimum> {
        override val id: Id<DbBrandMinimum>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandMinimumId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    @Enumerated(value = EnumType.STRING)
    private var countryGroup: CountryGroup? = null

    val country: Country?
        get() = cid.countryString.nullIfBlank()?.let { Country.from(it) }

    val geoConstraint: GeoConstraint
        get() = GeoConstraint(
            country = country?.iso3166alpha3,
            countryGroup = countryGroup,
        )

    val retailerRegion: RetailerRegion
        get() = geoConstraint.toRetailerRegion()

    @Column
    var firstOrderMinimumAmountCents: Long? = null

    @Column
    var reorderMinimumAmountCents: Long? = null

    @Column
    lateinit var currency: CurrencyUnit

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "brand_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var brand: DbBrand

    private constructor(dbBrand: DbBrand, brandMinimum: Brand.Minimum, currencyUnit: CurrencyUnit) : super() {
        val countryName = brandMinimum.retailerRegion!!.getCountry()?.name ?: ""
        cid = BrandMinimumId(dbBrand.token, countryName)
        brand = dbBrand
        countryGroup = brandMinimum.retailerRegion!!.getCountryGroup()
        currency = currencyUnit
        firstOrderMinimumAmountCents = brandMinimum.firstOrderMinimum?.amountCents
        reorderMinimumAmountCents = brandMinimum.reorderMinimum?.amountCents
    }

    override fun toWire(wireAdapter: WireAdapter): Brand.Minimum = toWire()

    fun toWire(): Brand.Minimum {
        val firstOrderMinimumAmountCents = firstOrderMinimumAmountCents
        val reorderMinimumAmountCents = reorderMinimumAmountCents

        return Brand.Minimum(
            country = country?.toString(),
            retailerRegion = retailerRegion,
            firstOrderMinimum = firstOrderMinimumAmountCents?.let { moneyOf(it, currency) },
            reorderMinimum = reorderMinimumAmountCents?.let { moneyOf(it, currency) },
        )
    }

    internal object Factory {
        fun maybeCreate(
            session: WriteSession,
            dbBrand: DbBrand,
            brandMinimum: Brand.Minimum,
        ): DbBrandMinimum? {
            val currencyUnit = brandMinimum.firstOrderMinimum?.currencyUnit()
                ?: brandMinimum.reorderMinimum?.currencyUnit()
                ?: return null

            return session.save(
                DbBrandMinimum(
                    dbBrand = dbBrand,
                    brandMinimum = brandMinimum,
                    currencyUnit = currencyUnit,
                ),
            )
        }
    }
}
