package com.faire.misk.web

data class HttpActionResourceNameContainer(
    private var resourceName: String,
) {
    @Synchronized
    fun getResourceName(): String = resourceName

    @Synchronized
    fun append(suffix: String) {
        resourceName = resourceName + suffix
    }
}
