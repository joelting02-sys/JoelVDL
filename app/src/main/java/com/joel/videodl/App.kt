package com.joel.videodl

import android.app.Application
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface EngineState {
    data object Initializing : EngineState
    data object Ready : EngineState
    data class Error(val message: String) : EngineState
}

class App : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)
        DownloadRepository.init(this)
        MediaLibraryRepository.init(this, DownloadRepository.tasks.value)
        NamiCreatorStore.init(this)
        appScope.launch {
            try {
                YoutubeDL.init(this@App)
                FFmpeg.init(this@App)
                Aria2c.init(this@App)
                _engineState.value = EngineState.Ready
            } catch (e: Exception) {
                _engineState.value = EngineState.Error(e.message ?: "引擎初始化失败")
            }
        }
    }

    companion object {
        private val _engineState = MutableStateFlow<EngineState>(EngineState.Initializing)
        val engineState: StateFlow<EngineState> = _engineState.asStateFlow()
    }
}
