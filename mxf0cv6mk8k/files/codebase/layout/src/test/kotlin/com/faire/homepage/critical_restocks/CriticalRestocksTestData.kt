package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.layout.CriticalRestocksThresholds
import org.joda.time.DateTime
import org.joda.time.DateTimeZone

internal object CriticalRestocksTestData {
    val NOW: DateTime = DateTime(1_725_000_000_000L, DateTimeZone.UTC)
    val RETAILER_TOKEN: Token<RETAILER> = Token.generate()
    val THRESHOLDS = CriticalRestocksThresholds()
    val REQUEST = CriticalRestocksRequest(
        retailerSessionData = FakeRetailerSessionData(retailerToken = RETAILER_TOKEN),
        uncapped = false,
        startedAtNanos = TestClock(NOW).nanoTime(),
    )

    fun products(count: Int): List<Token<PRODUCT>> = List(count) { Token.generate<PRODUCT>() }

    fun dueFinal(index: Int): Double = 0.3 - index * 0.001

    fun purchased(products: List<Token<PRODUCT>>): Result<CriticalRestocksPurchaseGateResult> = Result.success(
        CriticalRestocksPurchaseGateResult.Passed(
            thresholds = THRESHOLDS,
            candidates = products.mapIndexed { index, productToken ->
                CriticalRestocksCandidate(
                    productToken = productToken,
                    brandToken = Token.generate(),
                    dueFinal = dueFinal(index),
                    lastOrderedAt = NOW.minusDays(10),
                )
            },
        ),
    )
}
