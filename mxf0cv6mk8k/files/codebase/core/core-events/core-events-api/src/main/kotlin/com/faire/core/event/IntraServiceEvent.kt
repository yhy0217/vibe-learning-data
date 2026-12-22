package com.faire.core.event

@Retention(AnnotationRetention.RUNTIME)
annotation class IntraServiceEvent(val scope: IntraServiceEventScope)
