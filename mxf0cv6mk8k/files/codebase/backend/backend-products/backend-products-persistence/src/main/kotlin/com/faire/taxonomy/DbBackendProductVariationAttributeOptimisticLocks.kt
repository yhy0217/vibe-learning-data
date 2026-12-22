package com.faire.taxonomy

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.DbBackendProductVariationMap
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

/**
 * This table stores optimistic locks used when updating product variation
 * attribute values. The [attributeSetVersion] field should be updated by any
 * logic that creates, updates, or deletes any product variation attribute
 * values to prevent losing brand writes.
 */
@YawnEntity
@Entity(name = "product_variation_attribute_optimistic_locks")
@Table(name = "product_variation_attribute_optimistic_locks")
@TagProductArea(ProductArea.TAXONOMY)
class DbBackendProductVariationAttributeOptimisticLocks :
    DbTimestampedEntity {
    internal constructor(productVariationMap: DbBackendProductVariationMap) : super() {
        this.productVariationMap = productVariationMap
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductVariationAttributeOptimisticLocks>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    var attributeSetVersion: Long = 0

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn
    lateinit var productVariationMap: DbBackendProductVariationMap

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            productVariationMap: DbBackendProductVariationMap,
        ): DbBackendProductVariationAttributeOptimisticLocks {
            return session.save(
                DbBackendProductVariationAttributeOptimisticLocks(productVariationMap = productVariationMap),
            )
        }
    }
}
