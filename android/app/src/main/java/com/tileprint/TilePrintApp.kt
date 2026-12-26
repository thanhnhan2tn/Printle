package com.tileprint

import android.app.Application
import com.tileprint.data.TilePrintDatabase
import com.tileprint.data.TilePrintRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TilePrintApp : Application() {
    val database by lazy { TilePrintDatabase.getInstance(this) }
    val repository by lazy { TilePrintRepository(this, database) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            repository.ensureSeeded()
        }
    }
}
