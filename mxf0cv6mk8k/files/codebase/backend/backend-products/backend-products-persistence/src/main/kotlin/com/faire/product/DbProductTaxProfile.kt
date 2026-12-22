// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.common.ReducedTaxRate
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.products.tax.ProductTaxProfileEvent
import com.faire.proto.data.ProductCountryTaxTreatment
import com.faire.yawn.YawnEntity
import com.google.common.hash.HashCode
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Table(name = "product_tax_profiles")
@Immutable
@TagProductArea(ProductArea.TAXES)
class DbProductTaxProfile internal constructor() :
    DbTimestampedEntity(),
    DbEntity,
    SerializableForHibernateBugHHH7668,
    PublishableEntity<ProductTaxProfileEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductTaxProfile>
        protected set

    // Required to implement PublishableEntity
    @Transient
    override var version: Long = 0

    @Column(name = "reduce_rates_sha256_hash", nullable = false)
    lateinit var reduceRatesSha256Hash: ByteArray
        protected set

    val reducedRatesSha256HashAsString: String
        get() = HashCode.fromBytes(reduceRatesSha256Hash).toString()

    @Column(name = "country_tax_treatment_payload", nullable = true, length = 1024)
    @SerializeAsJson
    var countryTaxTreatment: ProductCountryTaxTreatment? = null
        protected set

    @OneToMany(fetch = FetchType.EAGER)
    @JoinColumn(name = "product_tax_profile_id")
    private var _productTaxProfileEntries = mutableListOf<DbProductTaxProfileEntry>()

    val productTaxProfileEntries: List<DbProductTaxProfileEntry>
        get() = _productTaxProfileEntries.toList()

    val reducedRates: List<ReducedTaxRate>
        get() = productTaxProfileEntries.map { it.reducedTaxRate }

    override fun getEvent(wireAdapter: WireAdapter): ProductTaxProfileEvent {
        return ProductTaxProfileEvent(
            reducedRatesSha256Hash = HashCode.fromBytes(reduceRatesSha256Hash).toString(),
            reducedRates = reducedRates.map { it.name },
            countryTaxTreatment = countryTaxTreatment,
        )
    }

    companion object {
        fun create(
            session: WriteSession,
            reducedRates: List<ReducedTaxRate>,
            countryTaxTreatment: ProductCountryTaxTreatment? = null,
        ): DbProductTaxProfile {
            val dbProductTaxProfile = DbProductTaxProfile()
            dbProductTaxProfile.id = Id.generate()
            dbProductTaxProfile.reduceRatesSha256Hash = ReducedTaxRate.hashReducedTaxRates(reducedRates, countryTaxTreatment)
            dbProductTaxProfile.countryTaxTreatment = countryTaxTreatment
            session.save(dbProductTaxProfile)

            for (reducedRate in reducedRates) {
                dbProductTaxProfile._productTaxProfileEntries.add(
                    DbProductTaxProfileEntry.create(
                        session = session,
                        dbProductTaxProfile = dbProductTaxProfile,
                        reducedTaxRate = reducedRate,
                    ),
                )
            }

            return dbProductTaxProfile
        }
    }
}
