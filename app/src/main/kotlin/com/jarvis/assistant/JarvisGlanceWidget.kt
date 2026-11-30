package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

class JarvisGlanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            JarvisWidgetContent(context)
        }
    }
}

@Composable
private fun JarvisWidgetContent(context: Context) {
    val voiceIntent = Intent(context, MainActivity::class.java).apply {
        putExtra("extra_open_voice_mode", true)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chatIntent = Intent(context, MainActivity::class.java).apply {
        putExtra("extra_open_tab", "chat")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xFF0B1221))
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .clickable(actionStartActivity(voiceIntent))
        ) {
            Text(
                text = "J.A.R.V.I.S.",
                style = TextStyle(
                    color = ColorProvider(Color(0xFF00E5FF)),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            )
            Text(
                text = "Tap to Speak",
                style = TextStyle(
                    color = ColorProvider(Color(0xFFF1F5F9)),
                    fontSize = 12.sp
                )
            )
        }
        Spacer(modifier = GlanceModifier.width(8.dp))
        Text(
            text = "Chat",
            modifier = GlanceModifier
                .background(Color(0xFF162440))
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(actionStartActivity(chatIntent)),
            style = TextStyle(
                color = ColorProvider(Color(0xFF93C5FD)),
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            )
        )
    }
}

class JarvisGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = JarvisGlanceWidget()
}
