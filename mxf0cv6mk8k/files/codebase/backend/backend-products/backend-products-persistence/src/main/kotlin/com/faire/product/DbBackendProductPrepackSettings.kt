// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductPrepackSettings
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Backend mirror of [com.faire.catalogs.persistence.prepack.DbCatalogProductPrepackSettings].
 * Replicated from catalogs via [ProductPrepackSettingsEvent].
 *
 * Absence of a row for a product means the default behaviour applies:
 * enableOpenSizingForUnpublishedPrePacks = true, i.e. -
 * individual options from unpublished prepacks can be sold.
 */
@YawnEntity
@TagProductArea(ProductArea.PREPACKS)
@Entity
@Table(name = "product_prepack_settings")
class DbBackendProductPrepackSettings internal constructor() :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductPrepackSettingsEvent> {

    @Transient
    override val id: Id<DbBackendProductPrepackSettings> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    var enableOpenSizingForUnpublishedPrePacks: Boolean = false

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: ProductPrepackSettingsEvent) {
        enableOpenSizingForUnpublishedPrePacks = event.enableOpenSizingForUnpublishedPrePacks
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductPrepackSettingsEvent) {
        productToken = event.productToken
    }

    fun toProto(): ProductPrepackSettings {
        return ProductPrepackSettings(
            productToken = productToken.id,
            enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
        )
    }
}
