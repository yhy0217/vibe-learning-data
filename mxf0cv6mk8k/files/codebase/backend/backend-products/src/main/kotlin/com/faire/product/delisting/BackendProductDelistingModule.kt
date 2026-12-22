// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.common.TokenType
import com.faire.core.event.EventPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.misk.inject.KAbstractModule
import com.faire.email.EmailCompilerModule
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED
import com.faire.email.EmailTemplate.BRAND_PRODUCTS_DELISTED_DMCA
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.product.delisting.dmca_email.BrandProductsDelistedDmcaEmailCompiler
import com.faire.product.safety.DbBackendAdminDelistedProduct
import com.faire.product.safety.DbBackendAdminProductDelistingReportingParty
import com.faire.products.AdminDelistedProductEvent
import com.faire.webserver.JerseyResourceModule
import java.time.Duration
import kotlin.reflect.KClass

internal object BackendProductDelistingModule : KAbstractModule() {
    override fun configure() {
        install(object : AbstractEntitiesModule() {
            override val entities: Set<KClass<out DbEntity>> = setOf(
                DbBackendAdminDelistedProduct::class,
                DbBackendAdminProductDelistingReportingParty::class,
            )

            override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
                TokenType.PRODUCT_DELISTING_REPORTING_PARTY to DbBackendAdminProductDelistingReportingParty::class,
            )
        })

        install(object : JerseyResourceModule() {
            override fun configure() {
                bindResource<AdminProductsDelistingApi>()
                bindResource<BrandProductsDelistingApi>()
            }
        })

        install(
            AmazonSqsQueueConfig
                .builder<BulkProductDelistingJob>()
                .queueName("delist-products")
                .handlerClass<BulkProductDelistingJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BulkProductRelistingJob>()
                .queueName("relist-products")
                .handlerClass<BulkProductRelistingJobHandler>()
                .maxAttempts(3)
                .maximumAgeOfOldestJob(Duration.ofHours(1))
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(object : EmailCompilerModule() {
            override fun bindEmailCompilers() {
                template(BRAND_PRODUCTS_DELISTED).to<ProductDelistedEmailMultistageCompiler>()
                template(BRAND_PRODUCTS_DELISTED_DMCA).to<BrandProductsDelistedDmcaEmailCompiler>()
            }
        })

        install(EventPublisherModule.create<AdminDelistedProductEvent>())
    }
}
