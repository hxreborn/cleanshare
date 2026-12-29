package eu.hxreborn.cleanshare.prefs

internal fun componentKey(
    packageName: String,
    activityName: String,
): String = "$packageName/$activityName"

internal fun isTargetFiltered(
    packageName: String?,
    activityName: String?,
    filteredTargets: Set<String>,
    mode: AppFilterMode,
): Boolean {
    if (packageName == null || filteredTargets.isEmpty()) return false
    val matched =
        packageName in filteredTargets ||
            (activityName != null && componentKey(packageName, activityName) in filteredTargets)
    return when (mode) {
        AppFilterMode.BLOCK -> matched
        AppFilterMode.ALLOW -> !matched
    }
}

internal fun selectedActivitiesForPackage(
    packageName: String,
    allActivityNames: List<String>,
    filteredTargets: Set<String>,
): Set<String> {
    val valid = allActivityNames.toSet()
    if (packageName in filteredTargets) return valid
    val prefix = "$packageName/"
    return filteredTargets
        .asSequence()
        .filter { it.startsWith(prefix) }
        .map { it.removePrefix(prefix) }
        .filter { it in valid }
        .toSet()
}

internal fun hasAnySelectionForPackage(
    packageName: String,
    filteredTargets: Set<String>,
): Boolean {
    val prefix = "$packageName/"
    return packageName in filteredTargets || filteredTargets.any { it.startsWith(prefix) }
}

internal fun togglePackageSelection(
    packageName: String,
    filteredTargets: Set<String>,
    selectWholeApp: Boolean,
): Set<String> {
    val prefix = "$packageName/"
    val base = filteredTargets.filterNot { it == packageName || it.startsWith(prefix) }.toSet()
    return if (selectWholeApp) base + packageName else base
}

internal fun toggleActivitySelection(
    packageName: String,
    activityName: String,
    allActivityNames: List<String>,
    filteredTargets: Set<String>,
    checked: Boolean,
): Set<String> {
    val current = selectedActivitiesForPackage(packageName, allActivityNames, filteredTargets)
    val updated = if (checked) current + activityName else current - activityName
    val prefix = "$packageName/"
    val base = filteredTargets.filterNot { it == packageName || it.startsWith(prefix) }.toSet()
    if (allActivityNames.isNotEmpty() && allActivityNames.all { it in updated }) {
        return base + packageName
    }
    return base + updated.map { componentKey(packageName, it) }
}
