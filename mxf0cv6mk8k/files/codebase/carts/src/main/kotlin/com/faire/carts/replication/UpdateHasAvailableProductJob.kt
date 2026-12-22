package com.faire.carts.replication

import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbBrandTable
import com.faire.carts.persistence.DbProductTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.RedisKeyFactory
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.redis.RedisClient
import com.faire.proto.data.Product
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimiterFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

internal data class UpdateHasAvailableProductJob(
    val brandToken: Token<BRAND>? = null,
    val brandTokens: Set<Token<BRAND>>? = null,
) : MqJob

@Singleton
@TagProductArea(ProductArea.CART)
internal class UpdateHasAvailableProductJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val redisClient: RedisClient,
    private val redisKeyFactory: RedisKeyFactory,
    rateLimiterFactory: RateLimiterFactory,
) : JobHandler<UpdateHasAvailableProductJob> {

    private val rateLimiterConfig = RateLimitConfiguration.CARTS_UPDATE_HAS_AVAILABLE_PRODUCT
    private val rateLimiter = rateLimiterFactory.get(rateLimiterConfig)

    override fun handle(job: UpdateHasAvailableProductJob): JobRun {
        // TODO(oren): Deprecate the batch handler after the single handler deploys.
        return if (job.brandTokens != null) {
            handleBatch(job.brandTokens)
        } else if (job.brandToken != null) {
            handleSingle(job.brandToken)
        } else {
            JobRun.done()
        }
    }

    fun canPublish(brandToken: Token<BRAND>): Boolean {
        val redisKey = redisKeyFactory.create(CACHE_NAME, brandToken.id)
        return redisClient.setIfNotPresent(redisKey, "1", DEFAULT_EXPIRATION.toMillis())
    }

    private fun unlockPublish(brandToken: Token<BRAND>) {
        val redisKey = redisKeyFactory.create(CACHE_NAME, brandToken.id)
        redisClient.delete(redisKey)
    }

    private fun handleSingle(brandToken: Token<BRAND>): JobRun {
        // Retry later if the brand was recently updated, to avoid collision.
        if (!rateLimiter.tryAcquire(brandToken)) {
            return JobRun.tryLater(
                "Brand is updated too frequently",
                duration = Duration.ofMillis(rateLimiterConfig.timeMillis),
            )
        }

        transactor.callPrimary { session ->
            val dbBrand = session.createYawnCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
            }.uniqueResult()

            if (dbBrand != null) {
                dbBrand.hasAvailableProduct = session.createYawnCriteria(DbProductTable) { products ->
                    addEq(products.brandToken, brandToken)
                    addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
                    addEq(products.state, Product.State.FOR_SALE)
                    addEq(products.preorderable, false)
                }.exists()
            }
        }

        unlockPublish(brandToken)
        return JobRun.done()
    }

    private fun handleBatch(brandTokens: Set<Token<BRAND>>): JobRun {
        transactor.callPrimary { session ->
            val dbBrands = brandTokens
                .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                .flatMap { chunk ->
                    session.createYawnCriteria(DbBrandTable) { brands ->
                        addIn(brands.token, chunk)
                    }.list()
                }

            val brandTokensWithAvailableProduct =
                dbBrands
                    .chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
                    .flatMap { chunk ->
                        session.createYawnProjectedCriteria(DbProductTable) { products ->
                            addIn(products.brandToken, chunk.map { it.token })
                            addEq(products.lifecycleState, Product.LifecycleState.PUBLISHED)
                            addEq(products.state, Product.State.FOR_SALE)
                            addEq(products.preorderable, false)
                            project(products.brandToken)
                        }.distinct().set()
                    }
                    .toSet()

            for (dbBrand in dbBrands) {
                dbBrand.hasAvailableProduct = dbBrand.token in brandTokensWithAvailableProduct
                session.update(dbBrand)
            }
        }

        return JobRun.done()
    }

    companion object {
        internal const val CACHE_NAME = "CartsUpdateHasAvailableProductJob"
        internal val DEFAULT_EXPIRATION: Duration = Duration.ofMinutes(1L)
    }
}
