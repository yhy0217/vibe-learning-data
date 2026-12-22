package com.faire.core.jobqueue.amazonsqs

import com.faire.common.test.ResettableFake
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Registers [InMemoryAmazonSqs] (and its underlying [InMemoryJobs]) as a [ResettableFake] so
 * that state is wiped before each test method when the Guice injector is cached.
 */
@Singleton
internal class ResettableInMemoryAmazonSqs @Inject constructor(
    private val inMemoryAmazonSqs: InMemoryAmazonSqs,
) : ResettableFake {
    override fun reset() = inMemoryAmazonSqs.reset()
}
