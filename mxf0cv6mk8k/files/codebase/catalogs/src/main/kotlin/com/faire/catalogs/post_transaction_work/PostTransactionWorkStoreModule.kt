package com.faire.catalogs.post_transaction_work

import com.faire.core.misk.inject.KAbstractModule

/**
 * Binds the durable-work store and the connection scope it runs in.
 *
 * Installed by the worker runtime ([PostTransactionWorkModule]) and by tools that operate on rows directly without
 * running workers, such as the dead-letter re-enqueue backfill. Guice installs this object once however many modules
 * install it.
 */
object PostTransactionWorkStoreModule : KAbstractModule() {
    override fun configure() {
        bind<PostTransactionWorkStore>().to<SqlDelightPostTransactionWorkStore>()
        bind<ConnectionScope>().to<TransactorConnectionScope>()
    }
}
