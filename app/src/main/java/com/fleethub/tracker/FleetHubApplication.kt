package com.fleethub.tracker

import android.app.Application
import com.fleethub.tracker.data.AccountRepository
import com.fleethub.tracker.web.SessionManager

class FleetHubApplication : Application() {
    lateinit var repository: AccountRepository
        private set

    lateinit var sessionManager: SessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AccountRepository(this)
        sessionManager = SessionManager(this, repository)
    }
}
