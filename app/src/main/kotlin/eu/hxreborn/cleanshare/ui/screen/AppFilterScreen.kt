@file:Suppress("ktlint:standard:function-naming")

package eu.hxreborn.cleanshare.ui.screen

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Deselect
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.hxreborn.cleanshare.R
import eu.hxreborn.cleanshare.prefs.AppFilterMode
import eu.hxreborn.cleanshare.prefs.hasAnySelectionForPackage
import eu.hxreborn.cleanshare.prefs.selectedActivitiesForPackage
import eu.hxreborn.cleanshare.prefs.toggleActivitySelection
import eu.hxreborn.cleanshare.prefs.togglePackageSelection
import eu.hxreborn.cleanshare.ui.component.BackButton
import eu.hxreborn.cleanshare.ui.component.ChoiceButtonGroup
import eu.hxreborn.cleanshare.ui.util.centeredContentWidth
import eu.hxreborn.cleanshare.ui.util.drawVerticalScrollbar
import eu.hxreborn.cleanshare.ui.util.rememberAppIcon
import eu.hxreborn.cleanshare.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val IconSize = 40.dp

private const val SYSTEM_FLAGS = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP

@Immutable
private data class ShareTargetActivity(
    val name: String,
    val label: String,
)

@Immutable
private data class ShareTargetApp(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val activities: List<ShareTargetActivity> = emptyList(),
    val user: UserHandle? = null,
)

private suspend fun loadShareTargets(context: Context): List<ShareTargetApp> =
    withContext(Dispatchers.IO) {
        (ownProfileTargets(context) + otherProfileTargets(context))
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

private fun ownProfileTargets(context: Context): List<ShareTargetApp> {
    val pm = context.packageManager
    val resolved =
        listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)
            .flatMap { action ->
                runCatching {
                    pm.queryIntentActivities(Intent(action).setType("*/*"), PackageManager.MATCH_ALL)
                }.getOrDefault(emptyList())
            }.filter { it.activityInfo?.applicationInfo != null }

    return resolved
        .groupBy { it.activityInfo.packageName }
        .map { (pkg, infos) ->
            val appInfo = infos.first().activityInfo.applicationInfo
            val appLabel = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(pkg)
            val activities =
                infos
                    .distinctBy { it.activityInfo.name }
                    .map { ri ->
                        val actName = ri.activityInfo.name
                        val actLabel =
                            runCatching { ri.loadLabel(pm).toString() }
                                .getOrDefault("")
                                .ifBlank { actName.substringAfterLast('.') }
                        ShareTargetActivity(name = actName, label = actLabel)
                    }.sortedWith(compareBy<ShareTargetActivity> { it.label.lowercase() }.thenBy { it.name })
            ShareTargetApp(
                packageName = pkg,
                label = appLabel,
                isSystem = appInfo.flags and SYSTEM_FLAGS != 0,
                activities = activities,
            )
        }
}

private fun otherProfileTargets(context: Context): List<ShareTargetApp> {
    val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return emptyList()
    val self = Process.myUserHandle()
    return runCatching { launcherApps.profiles }
        .getOrDefault(emptyList())
        .filter { it != self }
        .flatMap { user ->
            runCatching { launcherApps.getActivityList(null, user) }
                .getOrDefault(emptyList())
                .map { activity ->
                    ShareTargetApp(
                        packageName = activity.applicationInfo.packageName,
                        label = activity.label.toString(),
                        isSystem = activity.applicationInfo.flags and SYSTEM_FLAGS != 0,
                        user = user,
                    )
                }
        }
}

@Stable
private class ShareTargetsState(
    private val context: Context,
    private val scope: CoroutineScope,
    private val haptics: HapticFeedback,
) {
    var apps by mutableStateOf<List<ShareTargetApp>?>(null)
        private set

    var isRefreshing by mutableStateOf(false)
        private set

    var userRefreshCount by mutableStateOf(0)
        private set

    private var job: Job? = null

    fun refresh(userInitiated: Boolean = false) {
        if (userInitiated) {
            isRefreshing = true
            userRefreshCount++
        }
        if (job?.isActive == true) return
        job =
            scope.launch {
                try {
                    apps = loadShareTargets(context)
                    if (isRefreshing) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                } finally {
                    isRefreshing = false
                }
            }
    }
}

@Composable
private fun rememberShareTargets(): ShareTargetsState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val targets = remember(context) { ShareTargetsState(context, scope, haptics) }
    LifecycleResumeEffect(targets) {
        targets.refresh()
        onPauseOrDispose {}
    }
    return targets
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppFilterScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val targets = rememberShareTargets()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val haptics = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }
    var hideSystemApps by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars.union(WindowInsets.ime),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(R.string.pref_app_filter_title)) },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = { menuOpen = true }, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = stringResource(R.string.more_options),
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.app_filter_hide_system)) },
                            onClick = {
                                menuOpen = false
                                hideSystemApps = !hideSystemApps
                                haptics.performHapticFeedback(
                                    if (hideSystemApps) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff,
                                )
                            },
                            trailingIcon = { Checkbox(checked = hideSystemApps, onCheckedChange = null) },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.app_filter_refresh)) },
                            onClick = {
                                menuOpen = false
                                targets.refresh(userInitiated = true)
                            },
                            leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.app_filter_clear)) },
                            onClick = {
                                menuOpen = false
                                viewModel.setFilteredApps(emptySet())
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            },
                            leadingIcon = { Icon(Icons.Outlined.Deselect, contentDescription = null) },
                            enabled = state.filteredApps.isNotEmpty(),
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        AppFilterContent(
            innerPadding = innerPadding,
            scrollBehavior = scrollBehavior,
            targets = targets,
            hideSystemApps = hideSystemApps,
            onHideSystemApps = { hideSystemApps = it },
            mode = state.appFilterMode,
            selected = state.filteredApps,
            onModeChange = viewModel::setAppFilterMode,
            onTogglePackage = { pkg, checked ->
                haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                viewModel.setFilteredApps(
                    togglePackageSelection(pkg, state.filteredApps, selectWholeApp = checked),
                )
            },
            onToggleActivity = { app, activityName, checked ->
                haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                viewModel.setFilteredApps(
                    toggleActivitySelection(
                        packageName = app.packageName,
                        activityName = activityName,
                        allActivityNames = app.activities.map { it.name },
                        filteredTargets = state.filteredApps,
                        checked = checked,
                    ),
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AppFilterContent(
    innerPadding: PaddingValues,
    scrollBehavior: TopAppBarScrollBehavior,
    targets: ShareTargetsState,
    hideSystemApps: Boolean,
    onHideSystemApps: (Boolean) -> Unit,
    mode: AppFilterMode,
    selected: Set<String>,
    onModeChange: (AppFilterMode) -> Unit,
    onTogglePackage: (String, Boolean) -> Unit,
    onToggleActivity: (ShareTargetApp, String, Boolean) -> Unit,
) {
    val textFieldState = rememberTextFieldState()
    val query = textFieldState.text.toString()
    var expandedPackages by remember { mutableStateOf(emptySet<String>()) }

    val pinnedSelection = remember(targets.userRefreshCount) { selected }
    val apps = targets.apps
    val visibleApps =
        remember(apps, query, hideSystemApps, pinnedSelection) {
            apps
                ?.filter { app ->
                    (!hideSystemApps || !app.isSystem) &&
                        (
                            query.isBlank() ||
                                app.label.contains(query, ignoreCase = true) ||
                                app.packageName.contains(query, ignoreCase = true) ||
                                app.activities.any {
                                    it.label.contains(query, ignoreCase = true) ||
                                        it.name.contains(query, ignoreCase = true)
                                }
                        )
                }?.sortedWith(
                    compareByDescending<ShareTargetApp> { app ->
                        hasAnySelectionForPackage(
                            app.packageName,
                            app.activities.map { it.name },
                            pinnedSelection,
                        )
                    }.thenBy { it.label.lowercase() },
                )
        }
    val filtersActive = query.isNotBlank() || hideSystemApps
    val listState = rememberLazyListState()
    val pullState = rememberPullToRefreshState()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(pullState) {
        snapshotFlow { pullState.distanceFraction >= 1f }
            .distinctUntilChanged()
            .filter { it && !targets.isRefreshing }
            .collect { haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
    }

    Column(Modifier.fillMaxSize().padding(innerPadding).centeredContentWidth()) {
        ModeSelector(
            mode = mode,
            onModeChange = onModeChange,
            selectedCount = selected.size,
            modifier = Modifier.padding(top = 8.dp),
        )

        TextField(
            state = textFieldState,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            lineLimits = TextFieldLineLimits.SingleLine,
            placeholder = { Text(stringResource(R.string.app_filter_search_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { textFieldState.clearText() }) {
                        Icon(
                            Icons.Outlined.Clear,
                            contentDescription = stringResource(R.string.app_filter_clear_search),
                        )
                    }
                }
            },
            shape = SearchBarDefaults.inputFieldShape,
            colors =
                TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
        )

        PullToRefreshBox(
            isRefreshing = targets.isRefreshing,
            onRefresh = { targets.refresh(userInitiated = true) },
            modifier = Modifier.weight(1f),
            state = pullState,
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    state = pullState,
                    isRefreshing = targets.isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
        ) {
            if (visibleApps == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator()
                }
                return@PullToRefreshBox
            }
            LazyColumn(
                state = listState,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                        .drawVerticalScrollbar(listState),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (visibleApps.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            filtersActive = filtersActive,
                            onClearFilters = {
                                textFieldState.clearText()
                                onHideSystemApps(false)
                            },
                            modifier = Modifier.fillParentMaxWidth(),
                        )
                    }
                } else {
                    items(visibleApps, key = { it.packageName }) { app ->
                        val expanded = app.packageName in expandedPackages
                        AppRow(
                            app = app,
                            selected = selected,
                            expanded = expanded,
                            onToggleExpand = {
                                expandedPackages =
                                    if (expanded) {
                                        expandedPackages - app.packageName
                                    } else {
                                        expandedPackages + app.packageName
                                    }
                            },
                            onTogglePackage = { onTogglePackage(app.packageName, it) },
                            onToggleActivity = { activityName, checked ->
                                onToggleActivity(app, activityName, checked)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSelector(
    mode: AppFilterMode,
    onModeChange: (AppFilterMode) -> Unit,
    selectedCount: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        ChoiceButtonGroup(
            options = AppFilterMode.entries,
            selected = mode,
            onSelect = onModeChange,
            label = { stringResource(it.labelRes) },
        )
        AnimatedContent(
            targetState = mode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            label = "filter-mode-summary",
        ) { target ->
            Text(
                text =
                    if (selectedCount == 0) {
                        stringResource(target.zeroCountRes)
                    } else {
                        pluralStringResource(target.countSummaryRes, selectedCount, selectedCount)
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyState(
    filtersActive: Boolean,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Outlined.SearchOff,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(if (filtersActive) R.string.app_filter_empty else R.string.app_filter_empty_none),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (filtersActive) {
            TextButton(onClick = onClearFilters) {
                Text(stringResource(R.string.app_filter_clear_filters))
            }
        }
    }
}

@Composable
private fun AppRow(
    app: ShareTargetApp,
    selected: Set<String>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onTogglePackage: (Boolean) -> Unit,
    onToggleActivity: (String, Boolean) -> Unit,
) {
    val sizePx = with(LocalDensity.current) { IconSize.roundToPx() }
    val icon = rememberAppIcon(app.packageName, sizePx, app.user)

    if (app.activities.size <= 1) {
        val activityNames = remember(app.activities) { app.activities.map { it.name } }
        val checked = hasAnySelectionForPackage(app.packageName, activityNames, selected)
        ListItem(
            modifier =
                Modifier.toggleable(
                    value = checked,
                    role = Role.Checkbox,
                    onValueChange = onTogglePackage,
                ),
            leadingContent = { AppLeadingIcon(icon) },
            headlineContent = {
                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            supportingContent = {
                Text(app.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            trailingContent = {
                Checkbox(checked = checked, onCheckedChange = null)
            },
        )
        return
    }

    val activityNames = remember(app.activities) { app.activities.map { it.name } }
    val selectedActivities = selectedActivitiesForPackage(app.packageName, activityNames, selected)
    val toggleState =
        when {
            app.packageName in selected || activityNames.all { it in selectedActivities } -> ToggleableState.On
            selectedActivities.isEmpty() -> ToggleableState.Off
            else -> ToggleableState.Indeterminate
        }

    Column {
        ListItem(
            modifier = Modifier.clickable(onClick = onToggleExpand),
            leadingContent = { AppLeadingIcon(icon) },
            headlineContent = {
                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            supportingContent = {
                val summary =
                    if (toggleState == ToggleableState.Indeterminate) {
                        stringResource(
                            R.string.app_filter_targets_partial,
                            app.packageName,
                            selectedActivities.size,
                            app.activities.size,
                        )
                    } else {
                        stringResource(
                            R.string.app_filter_targets_count,
                            app.packageName,
                            app.activities.size,
                        )
                    }
                Text(summary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TriStateCheckbox(
                        state = toggleState,
                        onClick = { onTogglePackage(toggleState == ToggleableState.Off) },
                    )
                }
            },
        )
        AnimatedVisibility(visible = expanded) {
            Column {
                app.activities.forEach { activity ->
                    val isChecked = activity.name in selectedActivities
                    ListItem(
                        modifier =
                            Modifier
                                .toggleable(
                                    value = isChecked,
                                    role = Role.Checkbox,
                                    onValueChange = { onToggleActivity(activity.name, it) },
                                ).padding(start = 56.dp),
                        headlineContent = {
                            Text(
                                activity.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Text(
                                activity.name.substringAfterLast('.'),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Checkbox(checked = isChecked, onCheckedChange = null)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppLeadingIcon(icon: ImageBitmap?) {
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(IconSize))
    } else {
        Icon(
            Icons.Outlined.Android,
            contentDescription = null,
            modifier = Modifier.size(IconSize),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
