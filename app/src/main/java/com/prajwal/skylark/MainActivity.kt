package com.prajwal.skylark

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.prajwal.skylark.ui.App
import com.prajwal.skylark.ui.FeedViewModel
import com.prajwal.skylark.ui.SkylarkTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SkylarkTheme { App(viewModel<FeedViewModel>()) }
        }
    }
}
