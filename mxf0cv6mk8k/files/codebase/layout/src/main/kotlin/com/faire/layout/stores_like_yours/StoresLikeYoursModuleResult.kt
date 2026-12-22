package com.faire.layout.stores_like_yours

sealed interface StoresLikeYoursModuleResult<out T> {
    data class Available<T>(val data: T) : StoresLikeYoursModuleResult<T>

    data object Hidden : StoresLikeYoursModuleResult<Nothing>
}

internal fun <T> StoresLikeYoursModuleResult<T>?.availableOrNull(): T? {
    return (this as? StoresLikeYoursModuleResult.Available)?.data
}

internal fun <T> List<T>.asModuleResult(): StoresLikeYoursModuleResult<List<T>> {
    return if (isEmpty()) {
        StoresLikeYoursModuleResult.Hidden
    } else {
        StoresLikeYoursModuleResult.Available(data = this)
    }
}
