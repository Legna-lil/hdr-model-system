package com.example.frontend_android

import android.os.Bundle
import android.os.Build
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.core.content.ContextCompat
import com.example.frontend_android.feature.account.AccountScreen
import com.example.frontend_android.feature.account.AccountViewModel
import com.example.frontend_android.feature.recognition.RecognitionScreen
import com.example.frontend_android.feature.recognition.RecognitionViewModel
import com.example.frontend_android.feature.history.HistoryViewModel
import com.example.frontend_android.feature.history.HistoryScreen
import com.example.frontend_android.ui.theme.Frontend_androidTheme
import com.example.frontend_android.ui.components.ConsoleGlyph
import com.example.frontend_android.ui.components.ConsoleIcon

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as HdrApplication).repository
        val provider = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when (modelClass) {
                AccountViewModel::class.java -> AccountViewModel(repository) as T
                RecognitionViewModel::class.java -> RecognitionViewModel(repository) as T
                HistoryViewModel::class.java -> HistoryViewModel(repository) as T
                else -> throw IllegalArgumentException("未知页面状态类型")
            }
        })
        val account = provider[AccountViewModel::class.java]
        val recognition = provider[RecognitionViewModel::class.java]
        val history = provider[HistoryViewModel::class.java]
        setContent {
            Frontend_androidTheme(dynamicColor = false) {
                val session by account.session.collectAsStateWithLifecycle()
                val accountState by account.state.collectAsStateWithLifecycle()
                val recognitionState by recognition.state.collectAsStateWithLifecycle()
                val historyState by history.state.collectAsStateWithLifecycle()
                var destination by rememberSaveable { mutableStateOf("recognition") }
                fun hasLocalNetwork() = Build.VERSION.SDK_INT < 37 || ContextCompat.checkSelfPermission(this,
                    "android.permission.ACCESS_LOCAL_NETWORK") == PackageManager.PERMISSION_GRANTED
                var localNetwork by remember { mutableStateOf(hasLocalNetwork()) }
                val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> localNetwork = granted }
                DisposableEffect(lifecycle) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) localNetwork = hasLocalNetwork()
                    }
                    lifecycle.addObserver(observer)
                    onDispose { lifecycle.removeObserver(observer) }
                }
                LaunchedEffect(localNetwork) { if (localNetwork) account.connect() }
                Scaffold(containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                            NavigationBarItem(selected = destination == "recognition", onClick = { destination = "recognition" },
                                icon = { ConsoleIcon(ConsoleGlyph.Pen) }, label = { Text("数字识别") })
                            NavigationBarItem(selected = destination == "history", onClick = { destination = "history" },
                                icon = { ConsoleIcon(ConsoleGlyph.History) }, label = { Text("识别历史") })
                            NavigationBarItem(selected = destination == "account", onClick = { destination = "account" },
                                icon = { ConsoleIcon(ConsoleGlyph.Account) }, label = { Text("我的") })
                        }
                    }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding)) {
                        ConsoleHeader(destination)
                        if (!localNetwork) {
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text("连接电脑的本地服务需要局域网访问权限。")
                                    Row {
                                        TextButton(onClick = { permission.launch("android.permission.ACCESS_LOCAL_NETWORK") }) { Text("授权本地网络") }
                                        TextButton(onClick = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }) { Text("系统设置") }
                                    }
                                }
                            }
                        }
                        Box(Modifier.weight(1f).imePadding()) {
                            when (destination) {
                                "recognition" -> RecognitionScreen(session.user != null, recognitionState, recognition) { destination = "account" }
                                "account" -> AccountScreen(session, accountState, account)
                                "history" -> HistoryScreen(session, historyState, history) { destination = "account" }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsoleHeader(destination: String) {
    val title = when (destination) { "recognition" -> "手写数字识别"; "history" -> "识别历史"; else -> "我的" }
    val icon = when (destination) {
        "recognition" -> ConsoleGlyph.Pen
        "history" -> ConsoleGlyph.History
        else -> ConsoleGlyph.Account
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                ConsoleIcon(icon, Modifier.size(20.dp))
            }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
    }
}
