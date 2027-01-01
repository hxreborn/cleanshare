package eu.hxreborn.cleanshare.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareFilterTest {
    private val pkg = "com.example.social"
    private val actMessages = "com.example.social.DirectShareActivity"
    private val actFeed = "com.example.social.FeedShareActivity"
    private val actStories = "com.example.social.StoryShareActivity"
    private val allActs = listOf(actMessages, actFeed, actStories)

    @Test
    fun `empty filter never filters any target`() {
        assertFalse(isTargetFiltered(pkg, actMessages, emptySet(), AppFilterMode.BLOCK))
        assertFalse(isTargetFiltered(pkg, actMessages, emptySet(), AppFilterMode.ALLOW))
    }

    @Test
    fun `null package name is never filtered`() {
        assertFalse(isTargetFiltered(null, actMessages, setOf(pkg), AppFilterMode.BLOCK))
        assertFalse(isTargetFiltered(null, actMessages, setOf(pkg), AppFilterMode.ALLOW))
    }

    @Test
    fun `block mode matches whole package and specific activity`() {
        val targets = setOf("com.other.app", componentKey(pkg, actFeed))
        assertTrue(
            isTargetFiltered("com.other.app", "com.other.app.Any", targets, AppFilterMode.BLOCK),
        )
        assertTrue(isTargetFiltered(pkg, actFeed, targets, AppFilterMode.BLOCK))
        assertFalse(isTargetFiltered(pkg, actMessages, targets, AppFilterMode.BLOCK))
        assertFalse(isTargetFiltered(pkg, null, targets, AppFilterMode.BLOCK))
    }

    @Test
    fun `allow mode keeps only matching package or specific activity`() {
        val targets = setOf("com.other.app", componentKey(pkg, actMessages))
        assertFalse(
            isTargetFiltered("com.other.app", "com.other.app.Any", targets, AppFilterMode.ALLOW),
        )
        assertFalse(isTargetFiltered(pkg, actMessages, targets, AppFilterMode.ALLOW))
        assertTrue(isTargetFiltered(pkg, actFeed, targets, AppFilterMode.ALLOW))
        assertTrue(
            isTargetFiltered(
                packageName = "com.unlisted.app",
                activityName = "com.unlisted.app.A",
                filteredTargets = targets,
                mode = AppFilterMode.ALLOW,
            ),
        )
    }

    @Test
    fun `toggling whole package replaces any component entries`() {
        val initial = setOf("com.keep.app", componentKey(pkg, actFeed))
        assertEquals(
            setOf("com.keep.app", pkg),
            togglePackageSelection(pkg, initial, selectWholeApp = true),
        )
        assertEquals(
            setOf("com.keep.app"),
            togglePackageSelection(pkg, setOf("com.keep.app", pkg), selectWholeApp = false),
        )
    }

    @Test
    fun `unchecking one activity from whole package expands remaining activities`() {
        val result =
            toggleActivitySelection(
                packageName = pkg,
                activityName = actMessages,
                allActivityNames = allActs,
                filteredTargets = setOf(pkg),
                checked = false,
            )
        assertEquals(
            setOf(componentKey(pkg, actFeed), componentKey(pkg, actStories)),
            result,
        )
    }

    @Test
    fun `checking final activity collapses back to whole package`() {
        val partial = setOf(componentKey(pkg, actFeed), componentKey(pkg, actStories))
        val result =
            toggleActivitySelection(
                packageName = pkg,
                activityName = actMessages,
                allActivityNames = allActs,
                filteredTargets = partial,
                checked = true,
            )
        assertEquals(setOf(pkg), result)
    }

    @Test
    fun `unchecking last remaining activity removes package completely`() {
        val single = setOf(componentKey(pkg, actFeed))
        val result =
            toggleActivitySelection(
                packageName = pkg,
                activityName = actFeed,
                allActivityNames = allActs,
                filteredTargets = single,
                checked = false,
            )
        assertEquals(emptySet<String>(), result)
    }

    @Test
    fun `stale component entries not in current activities are ignored`() {
        val stale = setOf(componentKey(pkg, "com.example.social.RemovedActivity"))
        assertEquals(emptySet<String>(), selectedActivitiesForPackage(pkg, allActs, stale))
    }

    @Test
    fun `single-target package ignores stale activity keys`() {
        val singleAct = listOf(actFeed)
        val stale = setOf(componentKey(pkg, "com.example.social.RemovedActivity"))
        assertFalse(hasAnySelectionForPackage(pkg, singleAct, stale))
        assertTrue(hasAnySelectionForPackage(pkg, singleAct, setOf(componentKey(pkg, actFeed))))
        assertTrue(hasAnySelectionForPackage(pkg, singleAct, setOf(pkg)))
    }

    @Test
    fun `cross-profile package without activities uses package-only matching`() {
        val componentOnly = setOf(componentKey(pkg, actFeed))
        assertFalse(hasAnySelectionForPackage(pkg, emptyList(), componentOnly))
        assertTrue(hasAnySelectionForPackage(pkg, emptyList(), setOf(pkg)))
    }
}
