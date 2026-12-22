package com.faire.layout.persistence

import com.faire.catalogs.products.ProductPrepackSettingsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_prepack_settings")
internal class DbProductPrepackSettings :
    DbReplicatedEntity<ProductPrepackSettingsEvent>,
    SerializableForHibernateBugHHH7668 {
    @Transient
    override val id: Id<DbProductPrepackSettings> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var enableOpenSizingForUnpublishedPrePacks: Boolean = false
        protected set

    override fun sync(event: ProductPrepackSettingsEvent) {
        enableOpenSizingForUnpublishedPrePacks = event.enableOpenSizingForUnpublishedPrePacks
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductPrepackSettingsEvent) {
        productToken = event.productToken
    }

    internal fun hasRelevantChanges(event: ProductPrepackSettingsEvent): Boolean {
        return enableOpenSizingForUnpublishedPrePacks != event.enableOpenSizingForUnpublishedPrePacks
    }
}
