package com.example.frontend_android

import android.app.Application
import com.example.frontend_android.data.HdrRepository
import com.example.frontend_android.data.SessionStore

class HdrApplication : Application() {
    val repository by lazy { HdrRepository(SessionStore(this)) }
}
