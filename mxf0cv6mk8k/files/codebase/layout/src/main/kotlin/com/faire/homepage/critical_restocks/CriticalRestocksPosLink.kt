package com.faire.homepage.critical_restocks

internal data class CriticalRestocksPosLink(val linked: Boolean) {
    companion object {
        val NOT_LINKED = CriticalRestocksPosLink(linked = false)
    }
}
