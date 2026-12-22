// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.common.ReducedTaxRate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
@TagProductArea(ProductArea.TAXES)
class DbProductTaxProfileEntry internal constructor() : DbTimestampedEntity(), DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductTaxProfileEntry>
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productTaxProfile: DbProductTaxProfile
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var reducedTaxRate: ReducedTaxRate
        protected set

    companion object {
        internal fun create(
            session: WriteSession,
            dbProductTaxProfile: DbProductTaxProfile,
            reducedTaxRate: ReducedTaxRate,
        ): DbProductTaxProfileEntry {
            val dbProductTaxProfileEntry = DbProductTaxProfileEntry().apply {
                id = Id.generate()
                productTaxProfile = dbProductTaxProfile
                this.reducedTaxRate = reducedTaxRate
            }
            session.save(dbProductTaxProfileEntry)
            return dbProductTaxProfileEntry
        }
    }
}
