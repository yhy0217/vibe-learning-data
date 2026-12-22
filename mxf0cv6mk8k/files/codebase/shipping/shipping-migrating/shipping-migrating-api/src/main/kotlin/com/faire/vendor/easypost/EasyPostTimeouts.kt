package com.faire.vendor.easypost

/**
 * Shared EasyPost HTTP client timeouts and derived request deadlines for shipping RPCs and monolith
 * endpoints that call EasyPost (SWF label buy/rate fetch, return/buyback labels, insurance, pickups, trackers).
 *
 * [HIGHER_TIMEOUT_SECONDS] is used by the `@WithHigherTimeout` OkHttp client (e.g. `buyOrder`).
 * [EASYPOST_RPC_REQUEST_DEADLINE_SECONDS] is the `@Deadline` for those RPC handlers and their calling APIs.
 * Values must stay at or above the EasyPost client timeout plus [REQUEST_DEADLINE_BUFFER_SECONDS] so outbound
 * calls are not cancelled by [com.faire.core.http.OkHttpClientModule.DeadlineEnforcerInterceptor] first.
 */
object EasyPostTimeouts {
    const val HIGHER_TIMEOUT_SECONDS = 70L

    const val CHILD_USER_TIMEOUT_SECONDS = 20L

    /** Buffer between EasyPost HTTP client timeout and the next deadline layer (RPC or monolith). */
    const val REQUEST_DEADLINE_BUFFER_SECONDS = 30L

    /** Shipping `BuySwfRate` RPC — must be ≥ [HIGHER_TIMEOUT_SECONDS] for `buyOrder`. */
    const val EASYPOST_RPC_REQUEST_DEADLINE_SECONDS = HIGHER_TIMEOUT_SECONDS + REQUEST_DEADLINE_BUFFER_SECONDS
}
