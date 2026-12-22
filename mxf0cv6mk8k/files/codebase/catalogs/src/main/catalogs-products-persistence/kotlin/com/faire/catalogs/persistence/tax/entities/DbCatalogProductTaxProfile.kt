package com.faire.catalogs.persistence.tax.entities

import com.faire.common.ReducedTaxRate
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.Logger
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

private val logger = Logger.getLogger(ProductArea.CATALOGS_MIGRATION)

@YawnEntity
@Entity
@Table(name = "product_tax_profiles")
@Immutable
class DbCatalogProductTaxProfile :
    SerializableForHibernateBugHHH7668,
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<ProductTaxProfileEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductTaxProfile>
        protected set

    @Column
    override var sourceVersion: Long = 0

    // TODO(n+1): This is joined by both ID and this hash; Need to determine migration path.
    @Column(name = "reduce_rates_sha256_hash", nullable = false)
    lateinit var reduceRatesSha256Hash: ByteArray
        protected set

    @Column(name = "country_tax_treatment_payload", nullable = true, length = 1024)
    @SerializeAsJson
    var countryTaxTreatment: ProductCountryTaxTreatment? = null
        protected set

    @OneToMany(fetch = FetchType.EAGER)
    @JoinColumn(name = "product_tax_profile_id")
    private var _productTaxProfileEntries = mutableListOf<DbCatalogProductTaxProfileEntry>()

    val productTaxProfileEntries: List<DbCatalogProductTaxProfileEntry>
        get() = _productTaxProfileEntries.toList()

    val reducedRates: List<ReducedTaxRate>
        get() = productTaxProfileEntries.map { it.reducedTaxRate }

    override fun sync(event: ProductTaxProfileEvent) {
        reduceRatesSha256Hash = HashCode.fromString(event.reducedRatesSha256Hash).asBytes()
        countryTaxTreatment = event.countryTaxTreatment
        sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: ProductTaxProfileEvent) {
        super.syncChildEntities(session, event)
        // In the unlikely case that a reduced rate is created in the monolith DB before the PR adding the enum value is
        // deployed in catalogs, we want to have a very clear error message.
        val reducedRateEnums = event.reducedRates.map { reducedRateString ->
            try {
                ReducedTaxRate.valueOf(reducedRateString)
            } catch (e: IllegalArgumentException) {
                logger.error(
                    e,
                    "Invalid reduced tax rate $reducedRateString on profile " +
                        " with hash ${event.reducedRatesSha256Hash}. Is catalogs deployment delayed behind monolith?",
                )
                throw IllegalArgumentException(
                    "Invalid reduced tax rate $reducedRateString on profile with hash ${event.reducedRatesSha256Hash}",
                    e,
                )
            }
        }
        for (reducedRate in reducedRateEnums) {
            val dbEntry = DbCatalogProductTaxProfileEntry.create(
                session = session,
                dbProductTaxProfile = this,
                reducedTaxRate = reducedRate,
            )
            _productTaxProfileEntries.add(dbEntry)
        }
    }

    override fun initialize(session: WriteSession, event: ProductTaxProfileEvent) {
        this.id = Id.generate()
    }

    companion object {
        fun create(
            session: WriteSession,
            reducedRatesHash: ByteArray,
            reducedRates: List<ReducedTaxRate>,
        ): DbCatalogProductTaxProfile {
            val dbProductTaxProfile = DbCatalogProductTaxProfile()
            dbProductTaxProfile.id = Id.generate()
            dbProductTaxProfile.reduceRatesSha256Hash = reducedRatesHash
            session.save(dbProductTaxProfile)

            for (reducedRate in reducedRates) {
                dbProductTaxProfile._productTaxProfileEntries.add(
                    DbCatalogProductTaxProfileEntry.create(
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
