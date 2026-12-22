package com.faire.catalogs.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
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
 * Materialized view of product option GMV metrics.
 *
 * This table stores pre-computed USD GMV from `canonical.product_options.total_value_usd_lookback`
 * for the **30-day** and **180-day** lookback keys, to avoid recomputing aggregates at read time.
 * More lookback windows could be added later (e.g. 90-day) with new columns as needed.
 *
 * Design remarks:
 * - Only product options with GMV > 0 are materialized to minimize storage overhead
 * - Rows are kept up-to-date via periodic sync jobs
 * - Stale rows (representing product options that no longer have recent GMV) are automatically
 *   cleaned up by a periodic job
 *
 * @property productOptionToken The unique identifier for the product option (primary key)
 * @property last30DGmv 30-day GMV total, stored in the `gmv_30d` column
 * @property last180DGmv 180-day GMV total, stored in the `gmv_180d` column
 */
@YawnEntity
@Entity
@Table(name = "product_option_gmv")
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@LoggedEntity
class DbCatalogProductOptionGmv internal constructor() : DbTimestampedEntity() {

    @Transient
    override var id: Id<DbCatalogProductOptionGmv> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(name = "gmv_30d", nullable = false)
    var last30DGmv: Double = 0.0

    @Column(name = "gmv_180d", nullable = false)
    var last180DGmv: Double = 0.0

    constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        last180DGmv: Double,
        last30DGmv: Double = 0.0,
    ) : this() {
        this.productOptionToken = productOptionToken
        this.last30DGmv = last30DGmv
        this.last180DGmv = last180DGmv
    }
}
