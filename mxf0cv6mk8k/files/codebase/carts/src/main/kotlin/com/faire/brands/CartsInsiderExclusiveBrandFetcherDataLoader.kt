package com.faire.brands

import com.faire.brand.InsiderExclusiveBrandFetcher
import com.faire.brand.InsiderExclusiveBrandFetcher.DataLoader.InsiderWindow
import com.faire.carts.persistence.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsInsiderExclusiveBrandFetcherDataLoader @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) : InsiderExclusiveBrandFetcher.DataLoader {
    override fun loadInsiderExclusiveBrands(windows: Set<InsiderWindow>): Map<InsiderWindow, List<Token<BRAND>>> {
        val now = clock.currentDateTime()
        return windows.associateWith { window -> getBrandTokens(now, window) }
    }

    private fun getBrandTokens(now: DateTime, window: InsiderWindow): List<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            BrandQueries.findFirstActivatedSinceBrandTokens(
                session = session,
                now = now,
                firstActiveAt = now - window.duration,
            )
        }
    }
}
