package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS
import com.faire.core.session.RequestInformation
import com.faire.core.session.WriteModeAdjudicator
import com.faire.search.BrandProductTypeaheadTrieClient
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import java.util.concurrent.Executor

private val slowLogger = SlowLogger(Logger.getLogger(BRAND_PRODUCT_SEARCH_SUGGESTIONS))

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class BrandPageTrieWarmupExecutor

@Singleton
internal class BrandPageTrieWarmup @Inject constructor(
    private val client: BrandProductTypeaheadTrieClient,
    private val writeModeAdjudicator: WriteModeAdjudicator,
    private val requestInformation: ActionScopedOptional<RequestInformation>,
    @BrandPageTrieWarmupExecutor private val executor: Executor,
) {
    fun maybePublish(brandToken: Token<BRAND>, pageNumber: Long?) {
        val effectivePage = pageNumber ?: 1L
        if (effectivePage != 1L || writeModeAdjudicator.isReadOnly()) return
        if (requestInformation.getIfInScope()?.isPerfDarkReads == true) return

        try {
            executor.execute {
                client.maybePublishForBrandPageSearch(brandToken, effectivePage)
            }
        } catch (e: Exception) {
            slowLogger.warn("brand-page-trie-warmup-scheduling", e) {
                "Failed to schedule brand page trie warm-up"
            }
        }
    }
}
