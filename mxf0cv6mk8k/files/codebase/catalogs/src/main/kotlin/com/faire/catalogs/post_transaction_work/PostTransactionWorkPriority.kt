package com.faire.catalogs.post_transaction_work

/**
 * How urgently a queue's failures and delays need attention. Entries, order and meaning match the job framework's
 * `JobPriority` so PTW monitors follow the same rules as job monitors; it is kept separate so PTW does not depend on
 * the jobs API. Emitted as the `ptw_priority` tag on the queue's alertable metrics.
 */
enum class PostTransactionWorkPriority {
    /**
     * Serious user-visible or business impact if not processed. Pages the owner's on-call for errors and processing
     * delay.
     */
    CRITICAL,

    /**
     * May have user-visible or business impact, but no critical user journey depends on it. The default. Tickets the
     * owner's pod for errors.
     */
    NORMAL,

    /** Partial or delayed processing is tolerable. Tickets the owner's pod for errors. */
    LOW,

    /** Infrequent processing or significant delays are tolerable. Not monitored. */
    EXTRA_LOW,
    ;

    companion object {
        val DEFAULT = NORMAL
    }
}
