package com.faire.core.event

/** The root operation shared by every wrapper in a batch, so consumers inherit the publisher's root workload. */
internal data class CommonRootOperation(
    val id: String,
    val type: String?,
) {
    companion object {
        fun of(wrappers: List<EventWrapper<*>>): CommonRootOperation? {
            val id = wrappers.map { it.root_operation_id }.distinct().singleOrNull() ?: return null
            return CommonRootOperation(id, wrappers.first().root_operation_type)
        }
    }
}
