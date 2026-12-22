package com.faire.layout_compiler.layout_calculator

import com.faire.common.lazyWithReentrantLock
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.retailers.ApparelRetailerChecker
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivityFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider
import org.joda.time.Days

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ActionScopedLayoutCalculatorContextProvider @Inject constructor(
    private val retailerPreSignupActivityFetcher: RetailerPreSignupActivityFetcher,
    private val apparelRetailerChecker: ApparelRetailerChecker,
    private val clock: Clock,
    private val wireCache: WireCache,
) : ActionScopedProvider<LayoutCalculatorContext> {
    override fun get(): LayoutCalculatorContext {
        return RealLayoutCalculatorContext(
            retailerPreSignupActivityFetcher = retailerPreSignupActivityFetcher,
            apparelRetailerChecker = apparelRetailerChecker,
            clock = clock,
            wireCache = wireCache,
        )
    }
}

internal class RealLayoutCalculatorContext(
    private val retailerPreSignupActivityFetcher: RetailerPreSignupActivityFetcher,
    private val apparelRetailerChecker: ApparelRetailerChecker,
    private val clock: Clock,
    private val wireCache: WireCache,
) : LayoutCalculatorContext() {

    override val retailer by lazyWithReentrantLock {
        wireCache.getRetailer(retailerToken!!)!!
    }

    override val isApparelRetailer by lazyWithReentrantLock {
        apparelRetailerChecker.isApparelRetailer(retailerToken!!)
    }

    override val daysFromRetailerSignUp by lazyWithReentrantLock {
        retailer.createdAtMillis?.toDateTime()?.let { Days.daysBetween(it, clock.currentDateTime()).days } ?: 0
    }

    override val retailerPreSignUpActivity by lazyWithReentrantLock {
        if (daysFromRetailerSignUp <= MAX_DAYS_INCLUDE_PRE_SIGNUP_ACTIVITY) {
            retailerPreSignupActivityFetcher.getRetailerPreSignUpActivity(
                retailerToken = retailer.token!!.toToken(),
                retailerCreatedAt = retailer.createdAtMillis?.toDateTime(),
            )
        } else {
            null
        }
    }
}
