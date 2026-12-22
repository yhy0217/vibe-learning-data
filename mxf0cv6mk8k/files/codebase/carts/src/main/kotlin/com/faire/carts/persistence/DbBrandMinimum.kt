package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.address.toRetailerRegion
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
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
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@Embeddable
internal data class BrandMinimumId(
    @Column(name = "brand_token", updatable = false, nullable = false)
    var brandToken: Token<BRAND>,

    @Column(updatable = false, nullable = false)
    override var id: Id<DbBrandMinimum>,
) : CompositeId<DbBrandMinimum>

@YawnEntity
@Entity
@Table(name = "brand_minimums")
internal class DbBrandMinimum : DbEntity, DbCompositeKeyEntity<BrandMinimumId, DbBrandMinimum> {
    @EmbeddedId
    override lateinit var cid: BrandMinimumId
        protected set

    @Column
    @Version
    protected var version: Long = 0

    @Column
    @Enumerated(value = EnumType.STRING)
    var country: Country? = null
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var countryGroup: CountryGroup? = null
        protected set

    @Column
    var firstOrderMinimumAmountCents: Long? = null
        protected set

    @Column
    var reorderMinimumAmountCents: Long? = null
        protected set

    @Column
    lateinit var currency: CurrencyUnit
        protected set

    private val geoConstraint: GeoConstraint
        get() = GeoConstraint(country = country?.iso3166alpha3, countryGroup = countryGroup)

    fun toBrandMinimum(): Brand.Minimum {
        return Brand.Minimum(
            retailerRegion = geoConstraint.toRetailerRegion(),
            firstOrderMinimum = firstOrderMinimumAmountCents?.let { moneyOf(it, currency) },
            reorderMinimum = reorderMinimumAmountCents?.let { moneyOf(it, currency) },
        )
    }

    internal object Factory {
        fun maybeCreate(
            session: WriteSession,
            brandToken: Token<BRAND>,
            brandMinimum: Brand.Minimum,
        ): DbBrandMinimum? {
            val currencyUnit = brandMinimum.firstOrderMinimum?.currencyUnit()
                ?: brandMinimum.reorderMinimum?.currencyUnit()
                ?: return null

            val dbBrandMinimum = DbBrandMinimum()
            dbBrandMinimum.cid = BrandMinimumId(brandToken, Id.generate())
            dbBrandMinimum.country = brandMinimum.retailerRegion!!.getCountry()
            dbBrandMinimum.countryGroup = brandMinimum.retailerRegion!!.getCountryGroup()
            dbBrandMinimum.currency = currencyUnit
            dbBrandMinimum.firstOrderMinimumAmountCents = brandMinimum.firstOrderMinimum?.amountCents
            dbBrandMinimum.reorderMinimumAmountCents = brandMinimum.reorderMinimum?.amountCents
            session.save(dbBrandMinimum)
            return dbBrandMinimum
        }
    }
}
