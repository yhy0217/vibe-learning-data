package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.proto.data.BrandOrder
import javax.persistence.Column
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.MappedSuperclass

/**
 * Column layout shared by every entity mapped to the `brand_orders` table on the shipping side.
 *
 * `id`, `token`, `version` and `source_version` are deliberately excluded. The first two are mapped differently by each
 * subclass: shipping's CockroachDB copy is keyed on `token` and carries `source_version`, while MySQL-backed test
 * fixtures (and the monolith table) are keyed on `id`.
 *
 * The shipping service should not replicate brand order fields outside of validation for legacy flows. All net-new
 * flows should pass in required order data at service boundaries via request data.
 */
@MappedSuperclass
abstract class DbShippingBrandOrderBase : DbTimestampedEntity(), DbEntity {
    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandOrder.State
        protected set

    internal fun applyBrandOrderFields(
        brandToken: Token<BRAND>,
        state: BrandOrder.State,
    ) {
        this.brandToken = brandToken
        this.state = state
    }
}
