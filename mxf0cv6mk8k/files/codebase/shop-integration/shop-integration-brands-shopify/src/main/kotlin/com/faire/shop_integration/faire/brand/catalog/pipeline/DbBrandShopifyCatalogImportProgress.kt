package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@LoggedEntity
@YawnEntity
@Entity
@Table(name = "brand_shopify_catalog_import_progress")
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class DbBrandShopifyCatalogImportProgress : DbTimestampedEntity {
    internal constructor(
        brandCatalogImportToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        currentStage: BrandShopifyCatalogImportStage,
        status: BrandShopifyCatalogImportProgressStatus,
    ) : super() {
        this.brandCatalogImportToken = brandCatalogImportToken
        this.currentStage = currentStage
        this.status = status
    }

    @Transient
    override val id: Id<DbBrandShopifyCatalogImportProgress> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var brandCatalogImportToken: Token<FAIRE_SYNC_CATALOG_IMPORT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var currentStage: BrandShopifyCatalogImportStage

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: BrandShopifyCatalogImportProgressStatus

    @Column(nullable = false)
    var pullProductsProductCount: Int = 0

    @Column
    var pullProductsUpdatedSince: Instant? = null

    @Column(length = 512)
    var pullProductsShopifyCursor: String? = null

    @Column
    var pullProductsMaxUpdatedAt: Instant? = null

    @Column
    var pullProductsCompletedAt: DateTime? = null

    @Column
    var linkBySkuLastShopifyProductId: String? = null

    @Column(nullable = false)
    var linkBySkuProductCount: Int = 0

    @Column
    var linkBySkuCompletedAt: DateTime? = null

    @Column
    var unlinkedFaireOptionCount: Int? = null

    @Column
    @Enumerated(EnumType.STRING)
    var chosenPath: BrandShopifyCatalogImportPath? = null

    @Column
    var chosenAt: DateTime? = null

    @Column
    var createFaireProductsLastShopifyProductId: String? = null

    @Column(nullable = false)
    var createFaireProductsCreatedCount: Int = 0

    @Column(nullable = false)
    var createFaireProductsSkippedCount: Int = 0

    @Column(nullable = false)
    var createFaireProductsFailedCount: Int = 0

    @Column
    var createFaireProductsCompletedAt: DateTime? = null

    @Column(length = 1024)
    var lastFailureMessage: String? = null

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandCatalogImportToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        ): DbBrandShopifyCatalogImportProgress {
            return session.save(
                DbBrandShopifyCatalogImportProgress(
                    brandCatalogImportToken = brandCatalogImportToken,
                    currentStage = BrandShopifyCatalogImportStage.PULL_PRODUCTS,
                    status = BrandShopifyCatalogImportProgressStatus.RUNNING,
                ),
            )
        }
    }
}
