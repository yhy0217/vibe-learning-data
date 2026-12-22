package com.faire.catalogs.products

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.google.inject.Provides
import jakarta.inject.Singleton

/**
 * Test-only [Transactor] binding that routes [Transactor.callFollowerReadOnly] through
 * [Transactor.callPrimaryReadOnly].
 *
 * Production follower reads can lag ~4.8s. Installing this module makes every follower read
 * in the suite immediately consistent, which production does not provide. Currently used by
 * `CatalogsProductExpectedShipDateExpirationTaskTest` and `CatalogsProductLifecycleStateTest`;
 * new tests added to those classes inherit the same non-production consistency.
 */
object TestImmediatelyConsistentFollowerReadModule : KAbstractModule() {
    @Provides
    @Singleton
    internal fun provideTransactor(@CrdbReadWrite transactor: Transactor): Transactor =
        ImmediatelyConsistentFollowerReadTransactor(transactor)
}

private class ImmediatelyConsistentFollowerReadTransactor(
    private val delegate: Transactor,
) : Transactor by delegate {
    override fun <T> callFollowerReadOnly(block: KReadOnlySessionCall<T>): T = delegate.callPrimaryReadOnly(block = block)
}
