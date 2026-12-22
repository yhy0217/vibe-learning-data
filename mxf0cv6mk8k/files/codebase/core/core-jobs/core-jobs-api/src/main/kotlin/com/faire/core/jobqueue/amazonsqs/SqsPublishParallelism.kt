package com.faire.core.jobqueue.amazonsqs

private const val SEQUENTIAL_BATCHES = 1

object SqsPublishParallelism {
    private val parallelismOverride = ThreadLocal<Int?>()

    fun <T> withMaxParallelBatches(
        maxParallelBatches: Int,
        block: () -> T,
    ): T {
        require(maxParallelBatches >= SEQUENTIAL_BATCHES) {
            "maxParallelBatches must be at least $SEQUENTIAL_BATCHES but was $maxParallelBatches"
        }
        val previous = parallelismOverride.get()
        parallelismOverride.set(maxParallelBatches)
        try {
            return block()
        } finally {
            if (previous == null) {
                parallelismOverride.remove()
            } else {
                parallelismOverride.set(previous)
            }
        }
    }

    fun requestedMaxParallelBatches(): Int = parallelismOverride.get() ?: SEQUENTIAL_BATCHES
}
