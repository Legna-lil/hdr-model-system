package com.example.frontend_android.feature.account

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.frontend_android.data.Session
import com.example.frontend_android.ui.components.*

@Composable
fun AccountScreen(session: Session, state: AccountState, model: AccountViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        state.message?.let { Notice(it, state.error) }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val user = session.user
        if (user == null) {
            AuthBanner()
            Section("账号登录与注册") {
                if (session.token != null) {
                    Notice("正在确认或暂时无法确认登录身份；检查服务后可重试，也可退出旧会话。")
                    OutlinedButton(onClick = model::restore, enabled = !state.busy) { Text("重新确认身份") }
                    TextButton(onClick = model::logout) { Text("退出旧会话") }
                }
                key(session.revision) { AuthForm(state.busy, model) }
            }
        } else {
            Section("个人资料") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            ConsoleIcon(ConsoleGlyph.Account, Modifier.size(24.dp))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(user.nickname ?: user.username, style = MaterialTheme.typography.titleLarge)
                        Text("${if (user.role == "ADMIN") "管理员" else "普通用户"} · ID ${user.id}",
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text("用户名：${user.username}", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = model::restore, enabled = !state.busy) { Text("刷新个人信息") }
                    TextButton(onClick = model::logout) { Text("退出登录") }
                }
            }
            key(session.revision) {
                PasswordForm(state.busy, model::changePassword)
                AccountCancellation(user.username, state.busy, model::deactivate)
            }
        }
        Section("服务连接与设置") {
            Notice(state.connection, state.connected == false)
            Text("此检查仅确认Spring Boot健康状态；模型推理可用性以实际识别请求为准。", style = MaterialTheme.typography.bodySmall)
            if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = model::checkConnection, enabled = !state.checking) { Text("检查连接") }
            var address by remember(session.server) { mutableStateOf(session.server) }
            InputField("Spring Boot服务根地址", address, { address = it }, !state.busy, keyboard = KeyboardType.Uri)
            Text("模拟器：http://10.0.2.2:8080\n真机：填写同一Wi-Fi下电脑的IP和8080端口。更换服务会退出登录。", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { model.saveServer(address) }, enabled = !state.busy && address.trim().trimEnd('/') != session.server) { Text("保存服务地址") }
        }
        Text("识别由本地 Python 模型经 Spring Boot 提供。App 不保存手写图片。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun AuthBanner() {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(Color(0xFF251840), Color(0xFF5B3FA1))))
            .padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("手写数字识别", style = MaterialTheme.typography.headlineSmall, color = Color(0xFFFFF8F2))
            Text("登录后可使用真实模型。\n账号与 PC 端共用。", style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFEDE3FF))
        }
        Canvas(Modifier.size(76.dp).clip(MaterialTheme.shapes.large).background(Color(0x30FFFFFF))) {
            val unit = size.width / 12
            for (row in 1..10) for (column in 1..10) {
                drawCircle(Color(0x50EDE3FF), unit * .10f, Offset(column * unit + unit / 2, row * unit + unit / 2))
            }
            val stroke = Path().apply {
                moveTo(3.3f * unit, 4.1f * unit)
                quadraticTo(6f * unit, 4f * unit, 8.7f * unit, 3.4f * unit)
                quadraticTo(6.4f * unit, 6f * unit, 5.2f * unit, 9.2f * unit)
            }
            drawPath(stroke, Color(0xFFDDF5E9), style = Stroke(unit * .86f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun AuthForm(busy: Boolean, model: AccountViewModel) {
    var register by rememberSaveable { mutableStateOf(false) }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("登录", "注册").forEachIndexed { index, label ->
            SegmentedButton(
                selected = register == (index == 1),
                onClick = { register = index == 1; model.dismissMessage() },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                enabled = !busy
            ) { Text(label) }
        }
    }
    key(register) {
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var confirmation by remember { mutableStateOf("") }
        var nickname by remember { mutableStateOf("") }
        InputField("用户名", username, { username = it }, !busy)
        if (register) InputField("昵称（可选）", nickname, { nickname = it }, !busy)
        InputField("密码", password, { password = it }, !busy, password = true)
        if (register) {
            InputField("确认密码", confirmation, { confirmation = it }, !busy, password = true)
            Text("用户名3–32位字母/数字/下划线；密码6–64位，UTF-8不超过72字节。", style = MaterialTheme.typography.bodySmall)
        }
        Button(onClick = {
            if (register) model.register(username, password, nickname, confirmation) else model.login(username, password)
        }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium) { Text(if (register) "创建账号" else "登录") }
    }
}

@Composable
private fun PasswordForm(busy: Boolean, submit: (String, String, String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Section("账号安全") {
        Text("修改密码后，PC与手机端旧会话均会失效。")
        OutlinedButton(onClick = { expanded = !expanded }, enabled = !busy) { Text(if (expanded) "收起" else "修改密码") }
        if (expanded) {
            var old by remember { mutableStateOf("") }
            var new by remember { mutableStateOf("") }
            var confirmation by remember { mutableStateOf("") }
            InputField("原密码", old, { old = it }, !busy, password = true)
            InputField("新密码", new, { new = it }, !busy, password = true)
            InputField("确认新密码", confirmation, { confirmation = it }, !busy, password = true)
            Button(onClick = { submit(old, new, confirmation) }, enabled = !busy) { Text("确认修改密码") }
        }
    }
}
