package com.example.frontend_android.feature.account

import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.example.frontend_android.ui.components.InputField
import com.example.frontend_android.ui.components.Section

@Composable
fun AccountCancellation(username: String, busy: Boolean, submit: (String, String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    Section("注销账号") {
        Text("注销后删除用户记录，PC和手机旧会话均失效。同名可重新注册为全新账号，不继承旧数据或权限；模型及识别历史保留并解除账号关联。")
        OutlinedButton(onClick = { expanded = !expanded }, enabled = !busy,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Text(if (expanded) "收起注销表单" else "注销我的账号")
        }
        if (expanded) {
            var password by remember { mutableStateOf("") }
            var confirmation by remember { mutableStateOf("") }
            InputField("当前密码", password, { password = it }, !busy, password = true)
            InputField("输入“注销”确认", confirmation, { confirmation = it }, !busy)
            Button(onClick = { confirming = true }, enabled = !busy && password.isNotBlank() && confirmation == "注销",
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("注销账号") }
            if (confirming) {
                AlertDialog(onDismissRequest = { if (!busy) confirming = false },
                    title = { Text("确认注销 $username？") },
                    text = { Text("这不是退出登录。确认后该账号将无法继续使用，请确认已了解注销后果。") },
                    confirmButton = {
                        TextButton(onClick = { confirming = false; submit(password, confirmation) }, enabled = !busy) {
                            Text("确认注销", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = { TextButton(onClick = { confirming = false }, enabled = !busy) { Text("取消") } })
            }
        }
    }
}
