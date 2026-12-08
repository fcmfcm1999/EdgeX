package com.fan.edgex.config

import java.util.Locale

internal enum class FreezerAppStatus {
    InFreezerThawed,
    InFreezerFrozen,
    ExternalDisabled,
    Normal,
}

internal enum class FreezerFilterTab {
    InFreezer,
    Thawed,
    Frozen,
    All,
}

internal object FreezerAppPolicy {

    fun parseFreezerPackages(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(',')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toCollection(linkedSetOf())
    }

    fun statusOf(inFreezer: Boolean, isFrozen: Boolean): FreezerAppStatus =
        when {
            inFreezer && !isFrozen -> FreezerAppStatus.InFreezerThawed
            inFreezer && isFrozen -> FreezerAppStatus.InFreezerFrozen
            !inFreezer && isFrozen -> FreezerAppStatus.ExternalDisabled
            else -> FreezerAppStatus.Normal
        }

    fun sortRank(status: FreezerAppStatus): Int =
        when (status) {
            FreezerAppStatus.InFreezerThawed -> 0
            FreezerAppStatus.InFreezerFrozen -> 1
            FreezerAppStatus.ExternalDisabled -> 2
            FreezerAppStatus.Normal -> 3
        }

    fun matchesFilter(status: FreezerAppStatus, filter: FreezerFilterTab): Boolean =
        when (filter) {
            FreezerFilterTab.InFreezer ->
                status == FreezerAppStatus.InFreezerThawed || status == FreezerAppStatus.InFreezerFrozen
            FreezerFilterTab.Thawed -> status == FreezerAppStatus.InFreezerThawed
            FreezerFilterTab.Frozen -> status == FreezerAppStatus.InFreezerFrozen
            FreezerFilterTab.All -> true
        }

    fun defaultFilter(hasFreezerApps: Boolean): FreezerFilterTab =
        if (hasFreezerApps) FreezerFilterTab.InFreezer else FreezerFilterTab.All

    fun updateFreezerPackages(
        current: Set<String>,
        packageName: String,
        inFreezer: Boolean,
    ): Set<String> {
        val trimmed = packageName.trim()
        if (trimmed.isEmpty()) return current
        val next = LinkedHashSet(current)
        if (inFreezer) {
            next += trimmed
        } else {
            next -= trimmed
        }
        return next
    }

    fun <T> mergeLaunchableApps(
        enabledApps: List<T>,
        disabledCandidates: List<T>,
        freezerPackages: Set<String>,
        packageNameOf: (T) -> String,
        enabledOf: (T) -> Boolean,
        labelOf: (T) -> String,
    ): List<T> {
        val seen = linkedSetOf<String>()
        val merged = mutableListOf<T>()

        for (app in enabledApps) {
            val pkg = packageNameOf(app)
            if (pkg.isNotEmpty() && seen.add(pkg)) {
                merged.add(app)
            }
        }

        if (freezerPackages.isNotEmpty()) {
            for (app in disabledCandidates) {
                val pkg = packageNameOf(app)
                if (pkg.isNotEmpty() && pkg in freezerPackages && !enabledOf(app) && seen.add(pkg)) {
                    merged.add(app)
                }
            }
        }

        return merged.sortedBy { labelOf(it).lowercase(Locale.getDefault()) }
    }

    fun packagesToRefreeze(
        freezerPackages: Set<String>,
        enabledStateByPackage: Map<String, Boolean>,
    ): List<String> =
        freezerPackages.filter { pkg -> enabledStateByPackage[pkg] == true }
}
