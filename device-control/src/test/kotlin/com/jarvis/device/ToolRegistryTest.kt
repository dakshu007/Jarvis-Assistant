package com.jarvis.device

import com.google.common.truth.Truth.assertThat
import com.jarvis.core.model.RiskLevel
import org.junit.Test

class ToolRegistryTest {

    @Test
    fun `all required domains and risk classifications are registered`() {
        assertThat(ToolRegistry.allContracts.size).isAtLeast(28)
        assertThat(ToolRegistry.find("call_contact")?.riskLevel).isEqualTo(RiskLevel.PERSONAL)
        assertThat(ToolRegistry.find("send_sms")?.riskLevel).isEqualTo(RiskLevel.SENSITIVE)
        assertThat(ToolRegistry.find("toggle_flashlight")?.riskLevel).isEqualTo(RiskLevel.LOW)
        assertThat(ToolRegistry.find("unknown_shell_exec")).isNull()
    }
}
