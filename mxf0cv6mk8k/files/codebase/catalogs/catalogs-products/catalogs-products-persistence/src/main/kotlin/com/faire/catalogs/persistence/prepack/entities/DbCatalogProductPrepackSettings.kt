package com.faire.catalogs.persistence.prepack.entities

import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductPrepackSettings
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Stores product-level prepack settings that PDP uses to potentially filter
 * out individual options for products that sell as prepacks.
 *
 * A row is created automatically with [enableOpenSizingForUnpublishedPrePacks] = false when the
 * first prepack is created for a product (via [com.faire.catalogs.prepack.service.PrepackManager]).
 * It can subsequently be updated explicitly by the brand via the upsert endpoint (SPE).
 *
 * Absence of a row means the default behaviour applies:
 * individual options under a style that has no published prepacks can be sold,
 * i.e. [enableOpenSizingForUnpublishedPrePacks] = true.
 */
@TagProductArea(ProductArea.PREPACKS)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "product_prepack_settings")
class DbCatalogProductPrepackSettings :
    DbTimestampedEntity,
    PublishableEntity<ProductPrepackSettingsEvent> {

    @get:Transient
    override val id: Id<DbCatalogProductPrepackSettings>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    var enableOpenSizingForUnpublishedPrePacks: Boolean = false

    @Column
    @Version
    override var version: Long = 0
        protected set

    private constructor(
        productToken: Token<PRODUCT>,
        enableOpenSizingForUnpublishedPrePacks: Boolean,
    ) : super() {
        this.productToken = productToken
        this.enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductPrepackSettingsEvent {
        return ProductPrepackSettingsEvent(
            version = version,
            productToken = productToken,
            enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
        )
    }

    fun toProto(): ProductPrepackSettings {
        return ProductPrepackSettings(
            productToken = productToken.id,
            enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            enableOpenSizingForUnpublishedPrePacks: Boolean = false,
        ): DbCatalogProductPrepackSettings {
            return session.save(
                DbCatalogProductPrepackSettings(
                    productToken = productToken,
                    enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
                ),
            )
        }
    }
}
