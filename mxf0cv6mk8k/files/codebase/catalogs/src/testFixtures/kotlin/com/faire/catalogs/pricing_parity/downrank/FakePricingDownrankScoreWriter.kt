package com.faire.catalogs.pricing_parity.downrank

import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankScoreWriter
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankWriteResult
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
class FakePricingDownrankScoreWriter @Inject constructor() : PricingDownrankScoreWriter, ResettableFake {
    private val scoresByProductToken = mutableMapOf<Token<PRODUCT>, Long>()
    private val writeHistory = mutableListOf<WriteCall>()
    private var nextWriteResult = PricingDownrankWriteResult()
    private var nextException: (() -> Throwable)? = null
    private var partialApplyBeforeThrow: Boolean = false
    private var pendingWriteHook: ((WriteCall) -> Unit)? = null

    data class WriteCall(
        val activeScoresByProductToken: Map<Token<PRODUCT>, Long>,
        val liftedProductTokens: Set<Token<PRODUCT>>,
        val now: DateTime,
    )

    @Synchronized
    override fun reset() {
        scoresByProductToken.clear()
        writeHistory.clear()
        nextWriteResult = PricingDownrankWriteResult()
        nextException = null
        partialApplyBeforeThrow = false
        pendingWriteHook = null
    }

    @Synchronized
    fun failNextProducts(failedProductTokens: Set<Token<PRODUCT>>, cause: Throwable? = null) {
        nextWriteResult = PricingDownrankWriteResult(failedProductTokens = failedProductTokens, cause = cause)
    }

    @Synchronized
    fun throwOnNextWrite(
        applyActiveWritesBeforeThrow: Boolean = false,
        provider: () -> Throwable,
    ) {
        partialApplyBeforeThrow = applyActiveWritesBeforeThrow
        nextException = provider
    }

    @Synchronized
    fun setOnWriteHook(hook: ((WriteCall) -> Unit)?) {
        pendingWriteHook = hook
    }

    @Synchronized
    fun currentScores(): Map<Token<PRODUCT>, Long> = scoresByProductToken.toMap()

    @Synchronized
    fun writeCalls(): List<WriteCall> = writeHistory.toList()

    override fun write(
        activeScoresByProductToken: Map<Token<PRODUCT>, Long>,
        liftedProductTokens: Set<Token<PRODUCT>>,
        now: DateTime,
    ): PricingDownrankWriteResult {
        val call = WriteCall(
            activeScoresByProductToken = activeScoresByProductToken.toMap(),
            liftedProductTokens = liftedProductTokens.toSet(),
            now = now,
        )
        val hook: ((WriteCall) -> Unit)?
        val exceptionProvider: (() -> Throwable)?
        val applyBeforeThrow: Boolean
        val result: PricingDownrankWriteResult
        synchronized(this) {
            writeHistory += call
            hook = pendingWriteHook
            pendingWriteHook = null
            exceptionProvider = nextException
            nextException = null
            applyBeforeThrow = partialApplyBeforeThrow
            partialApplyBeforeThrow = false
            result = nextWriteResult
            nextWriteResult = PricingDownrankWriteResult()
            val failedTokens = result.failedProductTokens
            if (exceptionProvider == null) {
                for ((productToken, score) in activeScoresByProductToken) {
                    if (productToken !in failedTokens) {
                        scoresByProductToken[productToken] = score
                    }
                }
                for (productToken in liftedProductTokens) {
                    if (productToken !in failedTokens) {
                        scoresByProductToken[productToken] = PricingDownrankScores.LIFTED_SCORE
                    }
                }
            } else if (applyBeforeThrow) {
                for ((productToken, score) in activeScoresByProductToken) {
                    scoresByProductToken[productToken] = score
                }
            }
        }
        hook?.invoke(call)
        if (exceptionProvider != null) {
            throw exceptionProvider()
        }
        return result
    }
}
