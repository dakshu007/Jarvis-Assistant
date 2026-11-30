package com.jarvis.assistant

import com.google.common.truth.Truth.assertThat
import com.jarvis.core.model.JarvisFeatureMatrix
import org.junit.Test

class JarvisAppSmokeTest {
    @Test
    fun `feature matrix documents every core area honestly`() {
        assertThat(JarvisFeatureMatrix.entries).isNotEmpty()
        assertThat(JarvisFeatureMatrix.entries.any { it.area == "Wake Word" }).isTrue()
        assertThat(JarvisFeatureMatrix.entries.any { it.area == "Security" }).isTrue()
    }
}
