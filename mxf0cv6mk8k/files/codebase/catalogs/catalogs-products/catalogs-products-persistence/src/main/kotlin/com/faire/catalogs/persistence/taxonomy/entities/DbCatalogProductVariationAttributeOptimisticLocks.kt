package com.faire.catalogs.persistence.taxonomy.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

/**
 * This table stores optimistic locks used when updating product variation
 * attribute values. The [attributeSetVersion] field should be updated by any
 * logic that creates, updates, or deletes any product variation attribute
 * values to prevent losing brand writes.
 */
@YawnEntity
@Entity
@Table(name = "product_variation_attribute_optimistic_locks")
class DbCatalogProductVariationAttributeOptimisticLocks : DbTimestampedEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductVariationAttributeOptimisticLocks>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    var attributeSetVersion: Long = 0

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token")
    lateinit var product: DbCatalogProduct

    private constructor(product: DbCatalogProduct) : super() {
        this.id = Id.generate()
        this.product = product
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            product: DbCatalogProduct,
        ): DbCatalogProductVariationAttributeOptimisticLocks {
            return session.save(DbCatalogProductVariationAttributeOptimisticLocks(product))
        }
    }
}
