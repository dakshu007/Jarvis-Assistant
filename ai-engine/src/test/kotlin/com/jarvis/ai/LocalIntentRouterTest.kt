package com.jarvis.ai

import com.google.common.truth.Truth.assertThat
import com.jarvis.core.model.CommandIntentKind
import com.jarvis.core.model.PersonalityConfig
import org.junit.Test

class LocalIntentRouterTest {

    private val router = LocalIntentRouter()
    private val personality = PersonalityConfig()

    @Test
    fun `accepts primary Jarvis greeting locally`() {
        val res = router.route("Jarvis", personality, offlineOnly = true)
        assertThat(res).isInstanceOf(LocalRouteDecision.InstantReply::class.java)
        assertThat((res as LocalRouteDecision.InstantReply).text).contains("Yes, sir")

        val res2 = router.route("Hey Jarvis, are you there?", personality, offlineOnly = true)
        assertThat(res2).isInstanceOf(LocalRouteDecision.InstantReply::class.java)
    }

    @Test
    fun `routes Call Mom and all Section 22 commands accurately`() {
        val call = router.route("Call Mom", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(call.toolId).isEqualTo("call_contact")
        assertThat(call.arguments["query"].toString()).contains("Mom")

        val wa = router.route("Open WhatsApp", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(wa.toolId).isEqualTo("open_app")

        val yt = router.route("Open YouTube", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(yt.toolId).isEqualTo("open_app")

        val flash = router.route("Turn on flashlight", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(flash.toolId).isEqualTo("toggle_flashlight")

        val alarm = router.route("Set alarm for 6 AM", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(alarm.toolId).isEqualTo("set_alarm")
        assertThat(alarm.arguments["hour"].toString()).isEqualTo("6")

        val timer = router.route("Set timer for 10 minutes", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(timer.toolId).isEqualTo("set_timer")
        assertThat(timer.arguments["seconds"].toString()).isEqualTo("600")

        val vol = router.route("Increase volume", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(vol.toolId).isEqualTo("adjust_volume")

        val bat = router.route("What's my battery percentage?", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(bat.toolId).isEqualTo("get_device_status")

        val notif = router.route("Read important notifications", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(notif.toolId).isEqualTo("read_notifications")

        val rem = router.route("Remind me to drink water at 5 PM", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(rem.toolId).isEqualTo("save_note_or_reminder")

        val screen = router.route("What's on my screen?", personality, offlineOnly = false) as LocalRouteDecision.DirectTool
        assertThat(screen.toolId).isEqualTo("analyze_screen")

        val focus = router.route("Start focus routine", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(focus.toolId).isEqualTo("start_focus_session")

        val mem = router.route("Remember I prefer Tamil", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(mem.toolId).isEqualTo("save_memory_fact")

        val stop = router.route("Stop everything", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(stop.toolId).isEqualTo("stop_everything")

        val explain = router.route("What did you just do?", personality, offlineOnly = true) as LocalRouteDecision.DirectTool
        assertThat(explain.toolId).isEqualTo("explain_last_action")
    }

    @Test
    fun `detects compound commands as multi-step`() {
        val compound = router.route(
            "Turn on Bluetooth, open Spotify, play my workout playlist and set a timer for 45 minutes",
            personality,
            offlineOnly = false
        )
        assertThat(compound).isInstanceOf(LocalRouteDecision.CloudReasoning::class.java)
        assertThat((compound as LocalRouteDecision.CloudReasoning).kind).isEqualTo(CommandIntentKind.MULTI_STEP_TASK)
    }
}
