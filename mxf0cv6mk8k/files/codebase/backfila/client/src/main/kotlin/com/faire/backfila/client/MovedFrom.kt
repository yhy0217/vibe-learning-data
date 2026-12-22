package com.faire.backfila.client

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
annotation class MovedFrom(vararg val previousNames: String)
