package com.vani.app

import com.vani.app.executor.ShotPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShotPolicyTest {
    private fun w(sparse: Boolean = false, force: Boolean = false, streak: Int = 0, look: Boolean = false, pin: Boolean = false, web: Boolean = false) =
        ShotPolicy.wanted(sparse, force, streak, look, pin, web)

    @Test fun aNormalWebStepTakesNoScreenshot() = assertFalse(w(web = true))
    @Test fun aNormalNativeStepTakesNoScreenshot() = assertFalse(w())
    @Test fun aSparseTreeGetsOne() = assertTrue(w(sparse = true, web = true))
    @Test fun aFailureOrTheModelAskingGetsOne() = assertTrue(w(force = true))
    @Test fun twoUnchangedScreensGetOneButOneDoesNot() { assertFalse(w(streak = 1)); assertTrue(w(streak = 2)) }
    @Test fun neverOnASecureScreen() = assertFalse(w(sparse = true, force = true, streak = 5, pin = true))
    @Test fun noExtraShotWhenTheModelTakesItsOwnLook() = assertFalse(w(sparse = true, force = true, look = true))
}
