package com.faire.brands

import com.faire.brand.NewArrivalsBrandFetcher
import com.faire.brand.NewArrivalsBrandFetcher.DataLoader.NewArrivalsWindow
import com.faire.brand.NewArrivalsBrandFetcher.DataLoader.WindowCutoffs
import com.faire.carts.persistence.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsNewArrivalsBrandFetcherDataLoader @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) : NewArrivalsBrandFetcher.DataLoader {
    override fun loadNewArrivals(windows: Set<NewArrivalsWindow>): Map<NewArrivalsWindow, List<Token<BRAND>>> {
        val now = clock.currentDateTime()
        return windows.associateWith { window -> getBrandTokens(now, window) }
    }

    private fun getBrandTokens(now: DateTime, window: NewArrivalsWindow): List<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            val cutoffs = WindowCutoffs.of(window, now)

            BrandQueries.findNewArrivalBrandTokensFilteredByFyv(
                session = session,
                now = now,
                featuredNewArrivalsAtCutoff = cutoffs.featuredNewArrivalsAtCutoff,
                featuredNewArrivalsAtCutoffLowFYV = cutoffs.featuredNewArrivalsAtCutoffLowFYV,
                featuredNewArrivalsWithFDIncentiveCutoff = cutoffs.featuredNewArrivalsWithFDIncentiveCutoff,
                featuredNewArrivalsWithFDIncentiveCutoffLowFYV = cutoffs.featuredNewArrivalsWithFDIncentiveCutoffLowFYV,
                featuredNonNewArrivalsWithFDIncentiveCutoff = cutoffs.featuredNonNewArrivalsWithFDIncentiveCutoff,
            )
        }
    }
}
