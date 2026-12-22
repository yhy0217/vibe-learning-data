package com.faire.catalogs.post_transaction_work

import com.squareup.wire.Message

class FakePostTransactionWorkHandler<T : Message<T, *>>(
    private val onHandle: (T) -> Unit = {},
) : PostTransactionWorkHandler<T> {
    override fun handle(payload: T) = onHandle(payload)
}
