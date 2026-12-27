package eu.hxreborn.cleanshare

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ResolveInfo
import android.content.pm.ShortcutManager
import android.os.Bundle
import android.util.Log
import eu.hxreborn.cleanshare.hook.deletion.CheckboxHook
import eu.hxreborn.cleanshare.hook.deletion.DeletionHook
import eu.hxreborn.cleanshare.hook.deletionDelayMs
import eu.hxreborn.cleanshare.hook.filteredApps
import eu.hxreborn.cleanshare.hook.hideDirectShare
import eu.hxreborn.cleanshare.hook.hideQuickShare
import eu.hxreborn.cleanshare.hook.isAppFiltered
import eu.hxreborn.cleanshare.hook.loadHookPrefs
import eu.hxreborn.cleanshare.hook.refreshCrossUserPrefs
import eu.hxreborn.cleanshare.util.COLOROS_GALLERY_PACKAGE
import eu.hxreborn.cleanshare.util.PREFS_FILE_NAME
import eu.hxreborn.cleanshare.util.QUICK_SHARE_ACTIVITIES
import eu.hxreborn.cleanshare.util.debugLog
import eu.hxreborn.cleanshare.util.declaredMethod
import eu.hxreborn.cleanshare.util.findClass
import eu.hxreborn.cleanshare.util.findMethodByName
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

@PublishedApi
internal lateinit var module: CleanShareModule
    private set

private const val ANDROID_FRAMEWORK_PKG = "android"
private const val INTENT_RESOLVER_PKG = "com.android.intentresolver"
private const val AIAI_PKG = "com.google.android.as"

private fun isShareIntent(arg: Any?): Boolean =
    when ((arg as? Intent)?.action) {
        Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> true
        else -> false
    }

private val CHOOSER_CLASS_NAMES =
    listOf(
        "com.android.intentresolver.ChooserActivity",
        "com.android.internal.app.ChooserActivity",
    )

private val CHOOSER_ADAPTER_CLASS_NAMES =
    listOf(
        "com.android.intentresolver.ChooserListAdapter",
        "com.android.internal.app.ChooserListAdapter",
    )

private val CHOOSER_GRID_ADAPTER_CLASS_NAMES =
    listOf(
        "com.android.intentresolver.grid.ChooserGridAdapter",
        "com.android.intentresolver.ChooserGridAdapter",
        "com.android.internal.app.ChooserActivity\$ChooserGridAdapter",
    )

private val PACKAGE_MANAGER_CLASS_NAMES = listOf("android.app.ApplicationPackageManager")

private val ROW_COUNT_CALLER_NAMES = listOf("getItemCount", "getItemViewType")

class CleanShareModule : XposedModule() {
    companion object {
        const val TAG = "CleanShare"
    }

    private var remotePrefs: SharedPreferences? = null
    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        module = this
        log(
            Log.INFO,
            TAG,
            "loaded version=${BuildConfig.VERSION_NAME} process=${param.processName}",
        )
        remotePrefs =
            runCatching { getRemotePreferences(PREFS_FILE_NAME) }
                .onFailure { log(Log.WARN, TAG, "remote prefs unavailable", it) }
                .getOrNull()
        remotePrefs?.let { prefs ->
            runCatching { loadHookPrefs(prefs) }
                .onFailure { log(Log.WARN, TAG, "prefs load failed", it) }
            registerPrefsListener(prefs)
        }
    }

    private fun registerPrefsListener(prefs: SharedPreferences) {
        runCatching {
            val listener =
                SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
                    runCatching { loadHookPrefs(sp) }
                        .onFailure { log(Log.WARN, TAG, "prefs reload failed", it) }
                }
            prefsListener = listener
            prefs.registerOnSharedPreferenceChangeListener(listener)
        }.onFailure { log(Log.WARN, TAG, "prefs listener failed", it) }
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        when (param.packageName) {
            // The unbundled chooser has android:enabled="false" on Android 13
            // https://android.googlesource.com/platform/packages/modules/IntentResolver/+/android13-qpr1-release/AndroidManifest.xml
            ANDROID_FRAMEWORK_PKG, INTENT_RESOLVER_PKG -> {
                hookLowRam()
                hookServiceTargetCountFallback(param.classLoader)
                hookServiceTargetRowCountFallback(param.classLoader)
                hookScreenshotDelete(param.classLoader)
                hookTargetFilter(param.classLoader, "queryIntentActivitiesAsUser")
            }

            AIAI_PKG -> {
                hookShareTargets()
            }

            COLOROS_GALLERY_PACKAGE -> {
                hookTargetFilter(param.classLoader, "queryIntentActivities")
                hookQuickShareResolve(param.classLoader)
            }
        }
    }

    private fun hookLowRam() {
        runHookCatching {
            val method = ActivityManager::class.java.getDeclaredMethod("isLowRamDeviceStatic")
            method.isAccessible = true
            hook(method).intercept { chain ->
                debugLog { "intercept low-ram enabled=$hideDirectShare" }
                if (hideDirectShare) return@intercept true
                chain.proceed()
            }
            log(Log.INFO, TAG, "hooked low-ram")
        }.onFailure { log(Log.ERROR, TAG, "hook low-ram failed", it) }
    }

    // Fallback for ROMs where ART inlines isLowRamDeviceStatic() into ChooserListAdapter
    private fun hookServiceTargetCountFallback(classLoader: ClassLoader) {
        val clazz =
            findClass(classLoader, CHOOSER_ADAPTER_CLASS_NAMES) ?: run {
                log(Log.ERROR, TAG, "hook service-target-count failed reason=class-missing")
                return
            }
        runHookCatching {
            val method = clazz.getDeclaredMethod("getServiceTargetCount")
            method.isAccessible = true
            hook(method).intercept { chain ->
                debugLog { "intercept service-target-count enabled=$hideDirectShare" }
                if (hideDirectShare) return@intercept 0
                chain.proceed()
            }
            log(Log.INFO, TAG, "hooked service-target-count")
        }.onFailure { log(Log.ERROR, TAG, "hook service-target-count failed", it) }
    }

    // ART inlines the row count into getItemCount
    private fun hookServiceTargetRowCountFallback(classLoader: ClassLoader) {
        val clazz =
            findClass(classLoader, CHOOSER_GRID_ADAPTER_CLASS_NAMES) ?: run {
                log(Log.ERROR, TAG, "hook service-target-row-count failed reason=class-missing")
                return
            }
        val method =
            clazz.declaredMethod("getServiceTargetRowCount") ?: run {
                log(Log.INFO, TAG, "skip service-target-row-count reason=method-missing")
                return
            }
        runHookCatching {
            method.isAccessible = true
            hook(method).intercept { chain ->
                if (hideDirectShare) return@intercept 0
                chain.proceed()
            }
            val deoptimized =
                ROW_COUNT_CALLER_NAMES.count { name ->
                    clazz.declaredMethod(name)?.let { deoptimize(it) } == true
                }
            log(Log.INFO, TAG, "hooked service-target-row-count deoptimized=$deoptimized")
        }.onFailure { log(Log.ERROR, TAG, "hook service-target-row-count failed", it) }
    }

    private fun hookScreenshotDelete(classLoader: ClassLoader) {
        val chooserClass =
            findClass(classLoader, CHOOSER_CLASS_NAMES) ?: run {
                log(Log.ERROR, TAG, "hook chooser failed reason=class-missing")
                return
            }

        runHookCatching {
            val method = chooserClass.getDeclaredMethod("onCreate", Bundle::class.java)
            method.isAccessible = true
            hook(method).intercept { chain ->
                val activity = chain.thisObject as? Activity
                if (activity != null) refreshCrossUserPrefs(activity, remotePrefs)
                chain.proceed()
                if (activity != null) CheckboxHook.onChooserCreated(activity)
                null
            }
            log(Log.INFO, TAG, "hooked chooser-create")
        }.onFailure { log(Log.ERROR, TAG, "hook chooser-create failed", it) }

        val startSelected =
            findMethodByName(chooserClass, "startSelected") ?: run {
                log(Log.ERROR, TAG, "hook start-selected failed reason=method-missing")
                return
            }

        runHookCatching {
            startSelected.isAccessible = true
            hook(startSelected).intercept { chain ->
                chain.proceed()
                DeletionHook.onShareStarted(deletionDelayMs)
                null
            }
            log(Log.INFO, TAG, "hooked start-selected")
        }.onFailure { log(Log.ERROR, TAG, "hook start-selected failed", it) }
    }

    private fun hookShareTargets() {
        runHookCatching {
            val method =
                ShortcutManager::class.java
                    .getDeclaredMethod("getShareTargets", IntentFilter::class.java)
            method.isAccessible = true
            hook(method).intercept { chain ->
                debugLog { "intercept share-targets enabled=$hideDirectShare" }
                if (hideDirectShare) return@intercept emptyList<Any>()
                chain.proceed()
            }
            log(Log.INFO, TAG, "hooked share-targets")
        }.onFailure { log(Log.ERROR, TAG, "hook share-targets failed", it) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun hookTargetFilter(
        classLoader: ClassLoader,
        methodName: String,
    ) {
        val pmClass =
            findClass(classLoader, PACKAGE_MANAGER_CLASS_NAMES) ?: run {
                log(Log.ERROR, TAG, "hook target-filter failed reason=pm-class-missing")
                return
            }

        val methods = pmClass.declaredMethods.filter { it.name == methodName }
        if (methods.isEmpty()) {
            log(Log.ERROR, TAG, "hook target-filter failed reason=no-methods")
            return
        }

        val hooked =
            methods.count { method ->
                runHookCatching {
                    method.isAccessible = true
                    hook(method).intercept { chain ->
                        val result = chain.proceed()
                        val list = result as? MutableList<ResolveInfo> ?: return@intercept result
                        if (hideQuickShare) {
                            list.removeAll { it.activityInfo?.name in QUICK_SHARE_ACTIVITIES }
                        }
                        if (filteredApps.isNotEmpty() && isShareIntent(chain.args.firstOrNull())) {
                            list.removeAll { isAppFiltered(it.activityInfo?.packageName) }
                        }
                        result
                    }
                }.onFailure {
                    log(Log.ERROR, TAG, "hook target-filter overload failed", it)
                }.isSuccess
            }
        log(Log.INFO, TAG, "hooked target-filter overloads=$hooked/${methods.size}")
    }

    private fun hookQuickShareResolve(classLoader: ClassLoader) {
        val methods =
            findClass(classLoader, PACKAGE_MANAGER_CLASS_NAMES)
                ?.declaredMethods
                ?.filter { it.name == "resolveActivity" }
                .orEmpty()
        if (methods.isEmpty()) {
            log(Log.ERROR, TAG, "hook quick-share-resolve failed reason=no-methods")
            return
        }

        val hooked =
            methods.count { method ->
                runHookCatching {
                    method.isAccessible = true
                    hook(method).intercept { chain ->
                        val result = chain.proceed()
                        if (!hideQuickShare) return@intercept result
                        val activityName = (result as? ResolveInfo)?.activityInfo?.name
                        result.takeUnless { activityName in QUICK_SHARE_ACTIVITIES }
                    }
                }.onFailure {
                    log(Log.ERROR, TAG, "hook quick-share-resolve overload failed", it)
                }.isSuccess
            }
        log(Log.INFO, TAG, "hooked quick-share-resolve overloads=$hooked/${methods.size}")
    }
}

private inline fun <T> runHookCatching(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: Exception) {
        Result.failure(e)
    } catch (e: LinkageError) {
        Result.failure(e)
    }
