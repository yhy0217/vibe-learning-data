package com.faire.misk.web

import com.faire.common.tryWithSemaphore
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import java.util.concurrent.Semaphore

/**
 * A network interceptor that blocks all requests until released. This can be used in tests when some behaviour depends
 * on asynchronous processing. For example, metrics are flushed asynchronously, so if a test wants to assert on one,
 * it is not sufficient to just get the response back.
 */
class BlockingInterceptor : NetworkInterceptor {
    private val semaphore = Semaphore(1)

    override fun intercept(chain: NetworkChain) {
        semaphore.tryWithSemaphore {
            chain.proceed(chain.httpCall)
        }
    }

    fun waitForCompletion() {
        semaphore.acquire()
        semaphore.release()
    }

    @Singleton
    class Factory @Inject internal constructor() : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor = INSTANCE
    }

    companion object {
        val INSTANCE = BlockingInterceptor()
    }
}
