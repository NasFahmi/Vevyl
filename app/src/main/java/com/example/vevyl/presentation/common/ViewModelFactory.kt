package com.example.vevyl.presentation.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.vevyl.VevylApplication
import com.example.vevyl.di.AppContainer

@Composable
inline fun <reified VM : ViewModel> vevylViewModel(
    crossinline creator: (AppContainer) -> VM
): VM {
    val context = LocalContext.current.applicationContext as VevylApplication
    val factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return creator(context.container) as T
        }
    }
    return viewModel(factory = factory)
}
