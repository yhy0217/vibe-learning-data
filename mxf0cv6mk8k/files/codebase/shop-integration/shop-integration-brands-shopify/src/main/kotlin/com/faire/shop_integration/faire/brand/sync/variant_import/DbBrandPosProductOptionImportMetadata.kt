package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.yawn.YawnEntity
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
 * Tracks POS product option import metadata for brand integrations.
 *
 * For now the only metadata tracked is whether the product option was imported to Faire after the last time it was made
 * available to the integration.
 */
@YawnEntity
@Entity
@Table(name = "brand_pos_product_option_import_metadata")
internal class DbBrandPosProductOptionImportMetadata : DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandPosProductOptionImportMetadata>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var brandLink: DbBrandLink

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var posProductOption: DbPosProductOption

    @Column
    @Version
    var version: Long = 0

    @Column(name = "linked_to_faire", nullable = false)
    var wasMatchedAfterLastMadeAvailable: Boolean = false
}
