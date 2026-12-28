package com.suncli.groksocial.core

/**
 * Stable extension point for independently developed application features.
 * New features can implement this contract and register through the app's
 * feature registry without rewriting the application shell.
 */
interface FeatureModule {
    val id: String
    val displayName: String
    val description: String
    val enabledByDefault: Boolean get() = true
}

class FeatureRegistry(modules: List<FeatureModule>) {
    private val registered = modules.associateBy { it.id }

    fun all(): List<FeatureModule> = registered.values.sortedBy { it.displayName }

    fun find(id: String): FeatureModule? = registered[id]
}