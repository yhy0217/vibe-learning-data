package com.faire.catalogs.bulk_products.entities

import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.product.BrandProductsFilterRequest
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Id as JpaId

/**
 * What a large asynchronous catalog export contained, recorded alongside its chunks so the export batches list can
 * show it.
 */
@YawnEntity
@Entity
@Table(name = "bulk_product_export_runs")
@Immutable
@TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)
class DbCatalogsBulkProductExportRun : DbTimestampedEntity {

    @JpaId
    override lateinit var id: Id<DbCatalogsBulkProductExportRun>
        protected set

    @Column(name = "batch_operation_token")
    lateinit var batchOperationToken: Token<BATCH_OPERATION>
        protected set

    @Column(name = "include_unpublished")
    var includeUnpublished: Boolean = false
        protected set

    @Column(name = "selected_product_count")
    var selectedProductCount: Int? = null
        protected set

    @Column(name = "product_filters")
    private var encodedProductFilters: ByteArray? = null

    internal constructor(
        batchOperationToken: Token<BATCH_OPERATION>,
        includeUnpublished: Boolean,
        selectedProductCount: Int?,
        productFilters: BrandProductsFilterRequest?,
    ) : super() {
        this.id = Id.generate()
        this.batchOperationToken = batchOperationToken
        this.includeUnpublished = includeUnpublished
        this.selectedProductCount = selectedProductCount
        this.encodedProductFilters = productFilters?.let { BrandProductsFilterRequest.ADAPTER.encode(it) }
    }

    fun productFilters(): BrandProductsFilterRequest? {
        return encodedProductFilters?.let { BrandProductsFilterRequest.ADAPTER.decode(it) }
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            batchOperationToken: Token<BATCH_OPERATION>,
            includeUnpublished: Boolean,
            selectedProductCount: Int?,
            productFilters: BrandProductsFilterRequest?,
        ): DbCatalogsBulkProductExportRun {
            return session.save(
                DbCatalogsBulkProductExportRun(
                    batchOperationToken = batchOperationToken,
                    includeUnpublished = includeUnpublished,
                    selectedProductCount = selectedProductCount,
                    productFilters = productFilters,
                ),
            )
        }
    }
}
