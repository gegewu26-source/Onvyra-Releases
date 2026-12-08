package com.constx.onvyra.data.datastore

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BuiltinWuzhaModeAssetTest {
    @Test fun theRetiredModeIsNotBundledInTheApk() {
        val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
        assertFalse(assets.list("mode_injections").orEmpty().contains("wuzha.txt"))
    }
}
