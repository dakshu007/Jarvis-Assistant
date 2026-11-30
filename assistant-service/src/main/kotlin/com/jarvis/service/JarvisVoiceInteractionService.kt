package com.jarvis.service

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

class JarvisVoiceInteractionService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
    }
}

class JarvisVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession {
        return JarvisVoiceInteractionSession(this)
    }
}

class JarvisVoiceInteractionSession(
    private val serviceContext: Context
) : VoiceInteractionSession(serviceContext) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SessionDeps {
        fun coordinator(): JarvisCoordinator
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        // Launch JARVIS app voice experience cleanly without bypassing keyguard security
        val launch = serviceContext.packageManager.getLaunchIntentForPackage(serviceContext.packageName)?.apply {
            putExtra("extra_open_voice_mode", true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (launch != null) {
            serviceContext.startActivity(launch)
        }
        val deps = EntryPointAccessors.fromApplication(serviceContext.applicationContext, SessionDeps::class.java)
        deps.coordinator().triggerInteractiveVoiceTurn(speakGreeting = true)
        hide()
    }
}
