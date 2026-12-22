package com.faire.layout.samples

import com.faire.brand.ActiveLayoutBrandsCache
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.layout.persistence.DbSampleRequestProductTable
import com.faire.layout.persistence.DbSampleRequestTable
import com.faire.layout.persistence.ShopPreferencesQueries
import com.faire.layout.restrictions.fromLayoutBrand
import com.faire.layout.restrictions.fromRetailer
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.retailers.RetailerZipCodeProtector
import com.faire.samples.RealRetailerBrandSampleEligibilityChecker.DataLoader
import com.faire.samples.RetailerSampleProgramEnrollmentChecker
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutRetailerBrandSampleEligibilityCheckerDataLoader @Inject internal constructor(
    private val activeLayoutBrandsCache: ActiveLayoutBrandsCache,
    private val brandRestrictions: BrandRestrictions,
    private val clock: Clock,
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val retailerSampleProgramEnrollmentChecker: RetailerSampleProgramEnrollmentChecker,
    private val retailerZipCodeProtector: RetailerZipCodeProtector,
    private val transactor: Transactor,
    private val wireCache: WireCache,
) : DataLoader {
    override fun canAccessSampleProgram(retailerToken: Token<RETAILER>): Boolean {
        return retailerSampleProgramEnrollmentChecker.canAccessSampleProgram(retailerToken)
    }

    override fun retailerExists(retailerToken: Token<RETAILER>): Boolean {
        return wireCache.getRetailer(retailerToken) != null
    }

    override fun isRetailerEligibleToProspect(retailerToken: Token<RETAILER>): Boolean {
        val retailer = wireCache.getRetailer(retailerToken) ?: return false
        return retailer.blacklisted != true
    }

    override fun getActiveBrandTokens(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        return activeLayoutBrandsCache
            .getLayoutBrands(brandTokens = brandTokens)
            .filterValues { it.active == true }
            .keys
    }

    override fun getBrandsAllowingSamples(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return transactor.callReplicaReadOnly { session ->
            ShopPreferencesQueries.findBrandsAllowingSamples(
                session = session,
                brandTokens = brandTokens,
            )
        }
    }

    override fun countInboundSampleRequestsByBrand(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Long> {
        if (brandTokens.isEmpty()) return mapOf()

        val counts = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbSampleRequestProductTable) { sampleRequestProducts ->
                addEq(sampleRequestProducts.requested, true)

                val sampleRequests = join(sampleRequestProducts.sampleRequest)
                addEq(sampleRequests.retailerToken, retailerToken)
                addIn(sampleRequests.brandToken, brandTokens)
                project(
                    LayoutRetailerBrandSampleEligibilityCheckerDataLoader_BrandSampleCountProjection.create(
                        brandToken = YawnProjections.groupBy(sampleRequests.brandToken),
                        count = YawnProjections.countDistinct(sampleRequests.token),
                    ),
                )
            }.list().associate { it.brandToken to it.count }
        }
        return brandTokens.associateWith { counts[it] ?: 0L }
    }

    override fun getOrderedBrandTokens(retailerToken: Token<RETAILER>): Set<Token<BRAND>> {
        val retailer = wireCache.getRetailer(retailerToken) ?: return setOf()
        return retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
            retailerToken = retailerToken,
            lastOrderAt = retailer.lastOrderedAtMillis,
        )
    }

    override fun filterOrderableBrandsForRetailer(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        val layoutRetailer = wireCache.getRetailer(retailerToken) ?: return setOf()
        val brandTokenToLayoutBrand = activeLayoutBrandsCache.getLayoutBrands(brandTokens)
        if (brandTokenToLayoutBrand.isEmpty()) return setOf()

        val zipCodeProtectedBrandTokens = retailerZipCodeProtector.getBrands(retailerToken)
        val nonZipCodeProtectedBrandTokenToLayoutBrand = brandTokenToLayoutBrand
            .filterKeys { it !in zipCodeProtectedBrandTokens }
        if (nonZipCodeProtectedBrandTokenToLayoutBrand.isEmpty()) return setOf()

        val brandRestrictionsRetailer = BrandRestrictions.BrandRestrictionsRetailer.fromRetailer(layoutRetailer)
        return nonZipCodeProtectedBrandTokenToLayoutBrand
            .filterValues { layoutBrand ->
                !brandRestrictions.isBrandForbidden(
                    brand = BrandRestrictions.BrandRestrictionsBrand.fromLayoutBrand(layoutBrand),
                    retailer = brandRestrictionsRetailer,
                )
            }
            .keys
    }

    override fun countMonthlyInboundSampleRequests(retailerToken: Token<RETAILER>): Long {
        val createdAts = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbSampleRequestTable) { sampleRequests ->
                addEq(sampleRequests.retailerToken, retailerToken)
                project(sampleRequests.createdAt)
            }.list()
        }
        return MonthlySampleRequestCounter.countCreatedThisMonth(createdAts, clock)
    }

    override fun countMonthlyProspectedSampleRequests(retailerToken: Token<RETAILER>): Long {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbSampleRequestTable) { sampleRequests ->
                addEq(sampleRequests.retailerToken, retailerToken)
            }.rowCount()
        }
    }

    @YawnProjection
    data class BrandSampleCount(
        val brandToken: Token<BRAND>,
        val count: Long,
    )
}
