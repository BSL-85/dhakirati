package com.dhakirati.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.dhakirati.app.data.db.AppDatabase
import com.dhakirati.app.data.prefs.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DhakiratiApp : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var settingsStore: SettingsDataStore
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // فرض اللغة العربية واتجاه RTL على مستوى التطبيق بالكامل
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("ar"))

        database = AppDatabase.getInstance(this)
        settingsStore = SettingsDataStore(this)

        appScope.launch {
            AppDatabase.ensureSeedPersonas(this@DhakiratiApp)
        }
    }
}
