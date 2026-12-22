package com.faire.catalogs.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Materialized units sold for product options over rolling windows (L7D, L30D, and L90D).
 *
 * Rows are populated by the Data Science sync pipeline and used for velocity calculations
 * in signal computation. Only product options with units sold > 0 in the relevant window
 * are materialized — stale rows for options that stop selling are cleaned up by
 * [com.faire.catalogs.units_sold_sync.ProductOptionUnitsSoldSyncDeleteJobHandler].
 */
@YawnEntity
@Entity
@Table(name = "product_option_units_sold")
@TagProductArea(ProductArea.INVENTORY)
@LoggedEntity
class DbCatalogProductOptionUnitsSold internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_OPTION> {

    @Transient
    override var id: Id<DbCatalogProductOptionUnitsSold> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(name = "product_option_token", updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    val productOptionToken: Token<PRODUCT_OPTION>
        get() = token

    @Column(name = "units_sold_7d", nullable = false)
    var unitsSold7d: Long = 0L

    @Column(name = "units_sold_30d", nullable = false)
    var unitsSold30d: Long = 0L

    @Column(name = "units_sold_90d", nullable = false)
    var unitsSold90d: Long = 0L

    constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        unitsSold7d: Long,
        unitsSold30d: Long,
        unitsSold90d: Long,
    ) : this() {
        this.token = productOptionToken
        this.unitsSold7d = unitsSold7d
        this.unitsSold30d = unitsSold30d
        this.unitsSold90d = unitsSold90d
    }
}
