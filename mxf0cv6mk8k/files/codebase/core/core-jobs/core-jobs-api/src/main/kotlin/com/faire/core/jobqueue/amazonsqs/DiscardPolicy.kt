package com.faire.core.jobqueue.amazonsqs

import org.joda.time.Duration

/**
 * A configurable strategy for how to decide if a job should be discarded instead of handling.
 */
sealed interface DiscardPolicy {
    fun shouldDiscard(message: MessageWrapper): Boolean

    /**
     * Jobs are never discarded.
     */
    data object None : DiscardPolicy {
        override fun shouldDiscard(message: MessageWrapper): Boolean = false
    }

    /**
     * Jobs are discarded if the time between when the job was published and now is greater than the [maxAge].
     */
    class DiscardIfTooOld(private val maxAge: Duration) : DiscardPolicy {
        override fun shouldDiscard(message: MessageWrapper): Boolean {
            return message.age > maxAge
        }
    }
}
