package com.hfatech.artu.core

/** Every core test suite, in the order they run. */
object AllSuites {
    val suites: List<Suite> get() = TextSuites.all + FileSuites.all + AgentSuites.all
}
