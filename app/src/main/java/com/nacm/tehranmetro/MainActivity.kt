package com.nacm.tehranmetro

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nacm.tehranmetro.trip.TripScreen
import com.nacm.tehranmetro.trip.TripViewModel
import com.nacm.tehranmetro.ui.theme.TehranMetroTheme

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[TripViewModel::class.java]
        setContent {
            TehranMetroTheme {
                TripScreen(model.state.collectAsStateWithLifecycle().value, model) { LanguageManager.setLanguage(this, it) }
            }
        }
    }
}

