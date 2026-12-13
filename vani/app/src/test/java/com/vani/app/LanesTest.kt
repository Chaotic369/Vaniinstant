package com.vani.app

import com.vani.app.assistant.FileLaneStore
import com.vani.app.assistant.LaneEngine
import com.vani.app.assistant.LaneState
import com.vani.app.assistant.MemoryLaneStore
import com.vani.app.data.ActionDef
import com.vani.app.data.AppJson
import com.vani.app.data.SpeedLog
import com.vani.app.data.Step
import com.vani.app.data.StepType
import com.vani.app.executor.LaneProfile
import com.vani.app.executor.ScreenDriver
import com.vani.app.executor.StepExecutor
import com.vani.app.executor.VisionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LanesTest {

    private var nowMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        nowMs = 1_700_000_000_000L
        SpeedLog.reset()
        SpeedLog.clock = { nowMs }
        VisionState.mark("com.example.notes", false, nowMs)
    }

    @After
    fun tearDown() {
        SpeedLog.clock = { System.currentTimeMillis() }
        SpeedLog.reset()
        VisionState.mark("com.example.notes", false, System.currentTimeMillis())
    }

    private fun sampleAction(
        id: Long = 1L,
        pkg: String = "com.example.notes",
        name: String = "Open Notes",
        steps: List<Step> = listOf(
            Step(StepType.LAUNCH, value = pkg, timeoutMs = 5000, retries = 0),
            Step(StepType.GLOBAL, value = "recents", timeoutMs = 5000, retries = 0),
            Step(StepType.BACK, pkgAfter = "com.example.home", timeoutMs = 5000, retries = 0),
        ),
    ) = ActionDef(id = id, packageName = pkg, name = name, steps = steps)

    /** Proxy-based fake [ScreenDriver] advancing virtual time on pause/settle so tests are fast and deterministic. */
    private fun fakeDriver(
        initialPkg: String = "com.android.launcher",
        onLaunch: (String, (String) -> Unit) -> Boolean = { pkg, setPkg -> setPkg(pkg); true },
        onBack: ((String) -> Unit) -> Boolean = { setPkg -> setPkg("com.example.home"); true },
        onGlobal: (String) -> Boolean = { true },
        visionBlocked: () -> Boolean = { false },
    ): ScreenDriver {
        var curPkg = initialPkg
        val setPkg: (String) -> Unit = { curPkg = it }
        return Proxy.newProxyInstance(
            ScreenDriver::class.java.classLoader,
            arrayOf(ScreenDriver::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "toString" -> "FakeScreenDriver"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                "getTurbo" -> false
                "ownAppInFront" -> false
                "visionBlocked" -> visionBlocked()
                "currentPackage" -> curPkg
                "screenSize" -> 1080 to 2400
                "keyboardTop" -> 2400
                "lastUiEventMs" -> 0L
                "root" -> null
                "pause", "settle" -> {
                    val ms = (args?.getOrNull(0) as? Long) ?: 0L
                    nowMs += ms
                    Unit
                }
                "launch" -> onLaunch((args?.getOrNull(0) as? String).orEmpty(), setPkg)
                "launchAlt" -> false
                "back" -> onBack(setPkg)
                "global" -> onGlobal((args?.getOrNull(0) as? String).orEmpty())
                "swipe", "swipeBy", "tapAt", "doubleTapAt", "longPressAt", "holdAt", "submit", "submitFallback", "openUrl", "webSearch", "pinchRadii" -> true
                "ocrFind", "regionThumb" -> null
                "ocrLines" -> emptyList<Any>()
                "snapshot", "system" -> ""
                "tellUser" -> Unit
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    java.lang.Double.TYPE -> 0.0
                    else -> null
                }
            }
        } as ScreenDriver
    }

    private fun makeExecutor(drv: ScreenDriver, profile: LaneProfile, onSecure: () -> Unit): StepExecutor =
        StepExecutor(
            driver = drv,
            pollMs = profile.pollMs,
            settleStableMs = profile.settleStableMs,
            failOnNoEffect = true,
            softExpect = true,
            strict = true,
            clock = { nowMs },
            laneProfile = profile,
            onSecureScreen = onSecure,
        )

    private suspend fun runClean(engine: LaneEngine, action: ActionDef, count: Int = 1): List<String> {
        val notes = ArrayList<String>()
        repeat(count) {
            var laneNote = ""
            val err = engine.run(action, action.steps, emptyMap(), fakeDriver(), ::makeExecutor, {}) { laneNote = it }
            assertNull("Expected clean run #${it + 1} to succeed, got: $err", err)
            notes += laneNote
        }
        return notes
    }

    // ---- F19 §3.12 Acceptance Test 1 ----
    @Test
    fun acceptance1_newActionStartsAutoSlowAndPromotesAfterTenCleanRuns(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction()

        val initial = engine.resolve(action)
        assertFalse(initial.fast)
        assertEquals("auto", engine.state(action.id).mode)

        runClean(engine, action, 9)
        assertFalse("Should still be Slow after 9 clean runs", engine.resolve(action).fast)
        assertEquals(9, engine.state(action.id).streak)

        runClean(engine, action, 1)
        val promoted = engine.resolve(action)
        assertTrue("Should promote to Fast after 10 clean runs", promoted.fast)
        assertTrue(promoted.reason.contains("10 clean runs"))
    }

    // ---- F19 §3.12 Acceptance Test 2 ----
    @Test
    fun acceptance2_editingStepMakesNextRunSlow(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction()
        runClean(engine, action, 10)
        assertTrue(engine.resolve(action).fast)

        val edited = action.copy(steps = action.steps + Step(StepType.WAIT, value = "50"))
        val afterEdit = engine.resolve(edited)
        assertFalse(afterEdit.fast)
        assertTrue(afterEdit.reason.contains("clean run", ignoreCase = true))

        // Even when pinned Fast, an edited action must run Slow once to verify.
        engine.choose(edited, "fast")
        assertFalse(engine.resolve(edited).fast)
        runClean(engine, edited, 1)
        assertTrue("Pinned Fast should apply after verification run", engine.resolve(edited).fast)
    }

    // ---- F19 §3.12 Acceptance Test 3 ----
    @Test
    fun acceptance3_fastMissDownshiftsToSlowAndDemotes(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction()
        runClean(engine, action, 10)
        assertTrue(engine.resolve(action).fast)

        var backAttempts = 0
        val driver = fakeDriver(onBack = { setPkg ->
            backAttempts++
            if (backAttempts == 1) false else { setPkg("com.example.home"); true }
        })
        var laneNote = ""
        val err = engine.run(action, action.steps, emptyMap(), driver, ::makeExecutor, {}) { laneNote = it }

        assertNull("Slow recovery should finish cleanly", err)
        assertEquals(2, backAttempts)
        assertTrue("Expected downshift in lane summary: $laneNote", laneNote.contains("downshifted"))
        assertFalse("Action should be demoted to Slow after downshift", engine.resolve(action).fast)
        assertEquals(0, engine.state(action.id).streak)
        assertEquals(1, engine.state(action.id).downshifts)
        assertFalse(engine.state(action.id).needsAttention)
    }

    // ---- Gap 2: Needs attention when Slow also fails ----
    @Test
    fun slowFailureMarksActionNeedsAttentionAndClearsOnRecovery(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction()
        runClean(engine, action, 10)
        assertTrue(engine.resolve(action).fast)

        var backAttempts = 0
        val failingDriver = fakeDriver(onBack = { backAttempts++; false })
        var laneNote = ""
        val err = engine.run(action, action.steps, emptyMap(), failingDriver, ::makeExecutor, {}) { laneNote = it }

        assertNotNull("Expected failure when both Fast and Slow fail", err)
        assertEquals(2, backAttempts)
        assertTrue(laneNote.contains("needs attention"))
        val st = engine.state(action.id)
        assertTrue(st.needsAttention)
        assertTrue(st.attentionReason.isNotBlank())
        assertTrue(engine.resolve(action).needsAttention)

        // A subsequent clean Slow run clears needsAttention.
        runClean(engine, action, 1)
        assertFalse(engine.state(action.id).needsAttention)
        assertEquals("", engine.state(action.id).attentionReason)
    }

    // ---- F19 §3.12 Acceptance Test 4 + Gap 4 (Secure screen Always Slow lock) ----
    @Test
    fun acceptance4_hardLocksPinRiskyAndSecureScreensAlwaysSlow(): Unit = runBlocking {
        val store = MemoryLaneStore()
        var securePkg = false
        val engine = LaneEngine(store, clock = { nowMs }, isSecurePackage = { securePkg })

        val pinAction = sampleAction(id = 10, steps = listOf(Step(StepType.ENTER_PIN)))
        engine.choose(pinAction, "fast")
        assertTrue(engine.resolve(pinAction).locked)
        assertFalse(engine.resolve(pinAction).fast)

        val riskyAction = sampleAction(id = 11, name = "Pay rent")
        engine.choose(riskyAction, "fast")
        assertTrue(engine.resolve(riskyAction).locked)
        assertFalse(engine.resolve(riskyAction).fast)

        val bankingAction = sampleAction(id = 12, pkg = "com.phonepe.app", name = "Check balance")
        engine.choose(bankingAction, "fast")
        assertTrue(engine.resolve(bankingAction).locked)
        assertFalse(engine.resolve(bankingAction).fast)

        val normalAction = sampleAction(id = 13)
        runClean(engine, normalAction, 10)
        assertTrue(engine.resolve(normalAction).fast)

        // Runtime secure screen (FLAG_SECURE) locks the action to Always Slow.
        securePkg = true
        val lockedDecision = engine.resolve(normalAction)
        assertTrue(lockedDecision.locked)
        assertFalse(lockedDecision.fast)
        assertTrue(lockedDecision.reason.contains("secure", ignoreCase = true))

        // Marking secure permanently persists the Always Slow lock even after VisionState expires.
        securePkg = false
        engine.markSecure(normalAction.id, normalAction)
        engine.choose(normalAction, "fast")
        assertTrue(engine.resolve(normalAction).locked)
        assertFalse(engine.resolve(normalAction).fast)
    }

    // ---- F19 §3.12 Acceptance Test 5 ----
    @Test
    fun acceptance5_pinnedFastStillDownshiftsOnMiss(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction()
        runClean(engine, action, 1)
        engine.choose(action, "fast")
        assertTrue(engine.resolve(action).fast)

        var backAttempts = 0
        val driver = fakeDriver(onBack = { setPkg ->
            backAttempts++
            if (backAttempts == 1) false else { setPkg("com.example.home"); true }
        })
        var laneNote = ""
        val err = engine.run(action, action.steps, emptyMap(), driver, ::makeExecutor, {}) { laneNote = it }

        assertNull(err)
        assertEquals(2, backAttempts)
        assertTrue(laneNote.contains("downshifted"))
        assertEquals(1, engine.state(action.id).downshifts)
    }

    // ---- F19 §3.12 Acceptance Test 6 ----
    @Test
    fun acceptance6_togglePersistsAcrossRestart(): Unit = runBlocking {
        val tempFile = Files.createTempFile("vani_lanes_test_", ".json").toFile()
        try {
            val a1 = sampleAction(id = 101)
            val a2 = sampleAction(id = 102, name = "Archive")
            val engine1 = LaneEngine(FileLaneStore(tempFile), clock = { nowMs }, appVersion = { 10L })
            runClean(engine1, a1, 1)
            engine1.choose(a1, "fast")
            engine1.choose(a2, "slow")

            // Fresh engine backed by the same file simulates an app restart.
            val engine2 = LaneEngine(FileLaneStore(tempFile), clock = { nowMs }, appVersion = { 10L })
            assertEquals("fast", engine2.state(a1.id).mode)
            assertTrue(engine2.resolve(a1).fast)
            assertEquals("slow", engine2.state(a2.id).mode)
            assertFalse(engine2.resolve(a2).fast)
        } finally {
            tempFile.delete()
        }
    }

    // ---- F19 §3.12 Acceptance Test 7 ----
    @Test
    fun acceptance7_masterSwitchOffForcesEveryActionSlow(): Unit = runBlocking {
        var masterOn = true
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, allowFast = { masterOn }, appVersion = { 10L })
        val autoAction = sampleAction(id = 201)
        val pinnedAction = sampleAction(id = 202, name = "Pinned")
        runClean(engine, autoAction, 10)
        runClean(engine, pinnedAction, 1)
        engine.choose(pinnedAction, "fast")

        assertTrue(engine.resolve(autoAction).fast)
        assertTrue(engine.resolve(pinnedAction).fast)

        masterOn = false
        assertFalse(engine.resolve(autoAction).fast)
        assertFalse(engine.resolve(pinnedAction).fast)
        assertTrue(engine.resolve(autoAction).reason.contains("Settings"))
    }

    // ---- F19 §3.12 Acceptance Test 8 ----
    @Test
    fun acceptance8_exportImportDoesNotCarryLaneState(): Unit = runBlocking {
        val engine1 = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction(id = 301)
        runClean(engine1, action, 10)
        assertTrue(engine1.resolve(action).fast)

        // Export/import serializes ActionDef only; lane state stays local and resets on import.
        val exported = AppJson.encodeToString(action)
        val imported: ActionDef = AppJson.decodeFromString(exported)
        val engine2 = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        assertEquals("auto", engine2.state(imported.id).mode)
        assertEquals(0, engine2.state(imported.id).streak)
        assertFalse(engine2.resolve(imported).fast)
    }

    // ---- F19 §3.12 Acceptance Test 9 + Gap 1 (Speed >= 2x faster in Fast vs Slow) ----
    @Test
    fun acceptance9_fastMedianIsAtLeastTwiceAsFastAsSlowWithEqualAccuracy(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction(id = 401)

        val slowDurations = ArrayList<Long>()
        repeat(10) {
            val start = nowMs
            val err = engine.run(action, action.steps, emptyMap(), fakeDriver(), ::makeExecutor, {})
            assertNull(err)
            slowDurations += (nowMs - start)
        }
        assertTrue("Action must be promoted to Fast after 10 clean Slow runs", engine.resolve(action).fast)

        val fastDurations = ArrayList<Long>()
        repeat(10) {
            val start = nowMs
            val err = engine.run(action, action.steps, emptyMap(), fakeDriver(), ::makeExecutor, {})
            assertNull(err)
            fastDurations += (nowMs - start)
        }

        val slowMedian = slowDurations.sorted()[slowDurations.size / 2]
        val fastMedian = fastDurations.sorted()[fastDurations.size / 2]
        assertTrue("Expected Fast ($fastMedian ms) to be at least 2x faster than Slow ($slowMedian ms)", slowMedian >= fastMedian * 2)
        val fastPerStep = fastMedian / action.steps.size
        assertTrue("Expected Fast per-step ($fastPerStep ms) <= 500 ms", fastPerStep <= 500L)
    }

    // ---- Gap 3: Service restart mid-run forces next run to Slow ----
    @Test
    fun restartMidRunForcesNextRunSlow(): Unit = runBlocking {
        var lastRestart = 1000L
        val store = MemoryLaneStore()
        val engine = LaneEngine(store, clock = { nowMs }, appVersion = { 10L }, serviceRestartMs = { lastRestart })
        val action = sampleAction(id = 501)
        runClean(engine, action, 10)
        engine.choose(action, "fast")
        assertTrue(engine.resolve(action).fast)

        // Simulate accessibility service restarting during the run.
        val driver = fakeDriver(onGlobal = { lastRestart = 2000L; true })
        val err = engine.run(action, action.steps, emptyMap(), driver, ::makeExecutor, {})
        assertNull(err)

        val afterRestart = engine.resolve(action)
        assertFalse("Next run after mid-run service restart must be Slow", afterRestart.fast)
        assertTrue(afterRestart.reason.contains("restarted", ignoreCase = true))

        // Simulate a hard crash mid-run where inFlight remained true on disk.
        store.saveAll(mapOf(action.id.toString() to LaneState(mode = "fast", streak = 10, hash = action.steps.hashCode(), appVersion = 10L, inFlight = true)))
        assertFalse("Persisted inFlight flag must force next run to Slow", engine.resolve(action).fast)
    }

    // ---- Gap 5: One run at a time ----
    @Test
    fun oneRunAtATimeRefusesConcurrentSecondRun(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val a1 = sampleAction(id = 601, name = "First Action")
        val a2 = sampleAction(id = 602, name = "Second Action")

        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blockingDriver = fakeDriver(onLaunch = { pkg, setPkg ->
            setPkg(pkg)
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            true
        })

        val firstJob = async(Dispatchers.IO) {
            engine.run(a1, a1.steps, emptyMap(), blockingDriver, ::makeExecutor, {})
        }
        assertTrue("First run should enter execution", entered.await(5, TimeUnit.SECONDS))
        assertTrue(engine.isRunning())

        var secondLaunched = false
        val secondDriver = fakeDriver(onLaunch = { pkg, setPkg -> secondLaunched = true; setPkg(pkg); true })
        val secondErr = engine.run(a2, a2.steps, emptyMap(), secondDriver, ::makeExecutor, {})

        assertNotNull("Concurrent second run must be refused", secondErr)
        assertTrue(secondErr!!.contains("already running"))
        assertFalse("Second run must not execute any steps", secondLaunched)

        release.countDown()
        assertNull("First run should complete cleanly", firstJob.await())
        assertFalse(engine.isRunning())

        // After the first finishes, the second can run normally.
        assertNull(engine.run(a2, a2.steps, emptyMap(), secondDriver, ::makeExecutor, {}))
        assertTrue(secondLaunched)
    }

    // ---- Gap 7: App updates detected by longVersionCode ----
    @Test
    fun appVersionCodeChangeDemotesAction(): Unit = runBlocking {
        var versionCode = 100L
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { versionCode })
        val action = sampleAction(id = 701)

        runClean(engine, action, 10)
        assertTrue(engine.resolve(action).fast)
        assertEquals(100L, engine.state(action.id).appVersion)

        // Updating longVersionCode immediately demotes to Slow.
        versionCode = 101L
        val afterUpdate = engine.resolve(action)
        assertFalse(afterUpdate.fast)
        assertTrue(afterUpdate.reason.contains("updated", ignoreCase = true))

        // After an app update, 10 clean runs are required to re-promote.
        runClean(engine, action, 1)
        assertEquals(101L, engine.state(action.id).appVersion)
        assertEquals(10, engine.state(action.id).need)
        assertFalse(engine.resolve(action).fast)
    }

    // ---- Gap 6: Compact per-step logging ----
    @Test
    fun compactPerStepLinesLoggedForEachStepAndDownshift(): Unit = runBlocking {
        val engine = LaneEngine(MemoryLaneStore(), clock = { nowMs }, appVersion = { 10L })
        val action = sampleAction(id = 801)

        SpeedLog.beginRun("local", "open notes")
        var slowNote = ""
        val err1 = engine.run(action, action.steps, emptyMap(), fakeDriver(), ::makeExecutor, {}) { slowNote = it }
        assertNull(err1)

        val lines = SpeedLog.stepLines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("#1 LAUNCH slow ") && lines[0].endsWith(" OK"))
        assertTrue(lines[1].startsWith("#2 GLOBAL slow ") && lines[1].endsWith(" OK"))
        assertTrue(lines[2].startsWith("#3 BACK slow ") && lines[2].endsWith(" OK"))
        assertTrue(slowNote.contains("#1 LAUNCH slow"))
        assertTrue(slowNote.contains("#3 BACK slow"))

        // Promote to Fast, then trigger a downshift on step 3 and confirm fast->slow logging.
        runClean(engine, action, 9)
        assertTrue(engine.resolve(action).fast)
        SpeedLog.beginRun("local", "open notes")
        var backAttempts = 0
        val downshiftDriver = fakeDriver(onBack = { setPkg ->
            backAttempts++
            if (backAttempts == 1) false else { setPkg("com.example.home"); true }
        })
        assertNull(engine.run(action, action.steps, emptyMap(), downshiftDriver, ::makeExecutor, {}))
        val fastLines = SpeedLog.stepLines()
        assertEquals(3, fastLines.size)
        assertTrue(fastLines[0].contains(" fast "))
        assertTrue(fastLines[1].contains(" fast "))
        assertTrue(fastLines[2].contains(" fast->slow ") && fastLines[2].endsWith(" OK"))
    }
}
