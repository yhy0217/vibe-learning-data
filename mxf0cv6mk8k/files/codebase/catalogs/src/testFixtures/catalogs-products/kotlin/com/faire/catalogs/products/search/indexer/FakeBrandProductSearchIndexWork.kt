package com.faire.catalogs.products.search.indexer

import com.faire.catalogs.post_transaction_work.FakePostTransactionWorkPublisher
import com.faire.catalogs.post_transaction_work.FakePostTransactionWorkPublisher.PublishedWork
import com.faire.catalogs.post_transaction_work.PostTransactionWorkHandler
import com.faire.catalogs.post_transaction_work.PostTransactionWorkOrigin
import com.faire.catalogs.post_transaction_work.PostTransactionWorkPublisher
import com.faire.catalogs.products.search.indexer.service.BrandProductSearchIndexWorkQueue
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.products.search_index.BrandProductSearchIndexRefresh
import com.google.inject.Module
import com.google.inject.TypeLiteral
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Records the brand product search-index refreshes that writes publish as post-transaction work, in place of the real
 * store, so tests can assert which products a write queued for reindexing without draining the worker. Install it
 * over the app module under test with [overriding] and inject it into the test.
 */
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
@Singleton
class FakeBrandProductSearchIndexWork private constructor(
    private val publisher: FakePostTransactionWorkPublisher<BrandProductSearchIndexRefresh>,
) : PostTransactionWorkPublisher<BrandProductSearchIndexRefresh> by publisher, ResettableFake {
    @Inject
    constructor() : this(FakePostTransactionWorkPublisher(queueName = BrandProductSearchIndexWorkQueue.queueName))

    /** The product token of every recorded refresh, one entry per record, in publish order. */
    fun refreshedProducts(): List<Token<PRODUCT>> {
        return publisher.published.map { work ->
            checkNotNull(work.subject) { "Brand product search index work recorded without a product subject" }
                .toToken<PRODUCT>()
        }
    }

    fun refreshesFor(productToken: Token<PRODUCT>): List<BrandProductSearchIndexRefresh> {
        return publisher.published
            .filter { it.subject == productToken.id }
            .map { it.decode() }
    }

    fun originsFor(productToken: Token<PRODUCT>): List<PostTransactionWorkOrigin> {
        return publisher.published
            .filter { it.subject == productToken.id }
            .map { it.origin }
    }

    /** Runs every recorded refresh through [handler] in publish order, as the queue worker would, then clears them. */
    fun drainInto(handler: PostTransactionWorkHandler<BrandProductSearchIndexRefresh>) {
        val payloads = publisher.published.map { it.decode() }
        reset()
        for (payload in payloads) {
            handler.handle(payload)
        }
    }

    override fun reset() {
        publisher.reset()
    }

    private fun PublishedWork.decode(): BrandProductSearchIndexRefresh {
        return BrandProductSearchIndexRefresh.ADAPTER.decode(payload.toByteArray())
    }

    companion object {
        fun overriding(appModule: Module): Module = Modules.override(appModule).with(
            object : KAbstractModule() {
                override fun configure() {
                    bind(object : TypeLiteral<PostTransactionWorkPublisher<BrandProductSearchIndexRefresh>>() {})
                        .to(FakeBrandProductSearchIndexWork::class.java)
                }
            },
        )
    }
}
