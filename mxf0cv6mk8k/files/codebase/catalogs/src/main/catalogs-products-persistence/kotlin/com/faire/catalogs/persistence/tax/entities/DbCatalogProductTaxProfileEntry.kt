package com.faire.catalogs.persistence.tax.entities

import com.faire.common.ReducedTaxRate
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table

@YawnEntity
@Entity
@Table(name = "product_tax_profile_entries")
@Immutable
class DbCatalogProductTaxProfileEntry internal constructor() : DbTimestampedEntity(), DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductTaxProfileEntry>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productTaxProfile: DbCatalogProductTaxProfile
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var reducedTaxRate: ReducedTaxRate
        protected set

    companion object {
        internal fun create(
            session: WriteSession,
            dbProductTaxProfile: DbCatalogProductTaxProfile,
            reducedTaxRate: ReducedTaxRate,
        ): DbCatalogProductTaxProfileEntry {
            val dbProductTaxProfileEntry = DbCatalogProductTaxProfileEntry().apply {
                this.id = Id.generate()
                productTaxProfile = dbProductTaxProfile
                this.reducedTaxRate = reducedTaxRate
            }
            session.save(dbProductTaxProfileEntry)
            return dbProductTaxProfileEntry
        }
    }
}
