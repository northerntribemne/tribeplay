package com.kucnibioskop.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.crossfade
import com.kucnibioskop.tv.ui.AppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DEVICE_ID = runCatching { android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ANDROID_ID) }.getOrNull() ?: ""
        SingletonImageLoader.setSafe { ctx -> ImageLoader.Builder(ctx).crossfade(220).build() }
        WatchNextCleanup.runOnce(applicationContext)
        setContent { AppRoot(Prefs(this)) }
    }
}
