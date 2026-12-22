package com.example

import android.app.Application
import com.example.data.FreeMarketClient
import com.example.data.ZuhriRepository
import com.example.data.local.SettingsStore
import com.example.data.local.VaultDatabase
import com.example.service.SignalNotifier

class ZuhriApp : Application() {
    lateinit var notifier: SignalNotifier
        private set
    lateinit var database: VaultDatabase
        private set
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var marketClient: FreeMarketClient
        private set
    lateinit var repository: ZuhriRepository
        private set

    override fun onCreate() {
        super.onCreate()
        notifier = SignalNotifier(this)
        database = VaultDatabase.getInstance(this)
        settingsStore = SettingsStore(this)
        marketClient = FreeMarketClient()
        repository = ZuhriRepository(marketClient, database, settingsStore, notifier)
    }
}
