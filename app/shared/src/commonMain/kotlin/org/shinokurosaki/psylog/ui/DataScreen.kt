package org.shinokurosaki.psylog.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.shinokurosaki.psylog.NativeFilePicker
import org.shinokurosaki.psylog.core.common.RecordedTime
import org.shinokurosaki.psylog.core.common.toLocalParts
import org.shinokurosaki.psylog.core.security.MasterKeyInfo
import org.shinokurosaki.psylog.integration.backup.BackupVerificationResult
import org.shinokurosaki.psylog.integration.backup.IntegrityReport
import org.shinokurosaki.psylog.integration.backup.IntegritySeverity
import org.shinokurosaki.psylog.ui.theme.QLColors
import org.shinokurosaki.psylog.ui.theme.QuietDeleteButton
import org.shinokurosaki.psylog.ui.theme.QuietHeroPlate
import org.shinokurosaki.psylog.ui.theme.QuietPill
import org.shinokurosaki.psylog.ui.theme.QuietPrimaryButton
import org.shinokurosaki.psylog.ui.theme.QuietSegmentedRow
import org.shinokurosaki.psylog.ui.theme.QuietTextField
import org.shinokurosaki.psylog.ui.theme.QuietTonalButton

@Composable
fun DataScreen(
    totalPersonalRecords: Int,
    catalogCount: Int,
    enabled: Boolean,
    bottomPadding: PaddingValues,
    nativeFilePicker: NativeFilePicker,
    masterKeyInfo: MasterKeyInfo?,
    isAppLockEnabled: Boolean,
    onSetAppPasscode: (currentPasscode: String?, newPasscode: String) -> String?,
    onDisableAppLock: (currentPasscode: String) -> String?,
    onLockNow: () -> Unit,
    onRunIntegrityCheck: suspend () -> IntegrityReport?,
    onExportDoseCsv: suspend () -> String,
    onImportDoseCsv: suspend (String) -> String,
    onCreateBackup: suspend (includeCatalog: Boolean, passphrase: String?) -> Triple<String, String, Boolean>?,
    onVerifyBackup: (backupJson: String, passphrase: String?) -> BackupVerificationResult?,
    onRestoreBackup: suspend (backupJson: String, passphrase: String?) -> String,
    onClearAllData: suspend (includeCatalog: Boolean) -> Unit,
) {
    val c = QLColors
    var integrityReport by remember { mutableStateOf<IntegrityReport?>(null) }
    var includeCatalog by remember { mutableStateOf(true) }
    var backupPassphrase by remember { mutableStateOf("") }
    var payloadText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var lockFeedback by remember { mutableStateOf<String?>(null) }
    var clearIncludeCatalog by remember { mutableStateOf(false) }
    var confirmingClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = bottomPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            QuietHeroPlate {
                Text("本地双库", style = MaterialTheme.typography.labelMedium, color = c.inkSecondary)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(totalPersonalRecords.toString(), style = MaterialTheme.typography.displayLarge, color = c.ink)
                    Text(
                        text = "条个人记录",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.inkTertiary,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    QuietPill("personal.sqlite", highlighted = true)
                    QuietPill("drug_catalog.sqlite · $catalogCount")
                    if (masterKeyInfo != null) {
                        QuietPill(
                            text = if (masterKeyInfo.osProtected) "AES-256-GCM 已保护" else "AES-256-GCM",
                            highlighted = masterKeyInfo.osProtected,
                        )
                    }
                    if (isAppLockEnabled) {
                        QuietPill("应用锁已开启", rose = true)
                    }
                }
                QuietPrimaryButton(
                    text = "运行完整性检查",
                    onClick = { scope.launch { integrityReport = onRunIntegrityCheck() } },
                    enabled = enabled,
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // 1. Integrity results
                val rep = integrityReport
                QuietSegmentedRow(
                    index = 0,
                    count = 5,
                    title = "完整性诊断",
                    value = when {
                        rep == null -> "未检查"
                        rep.hasErrors -> "发现异常"
                        rep.issues.isEmpty() -> "正常"
                        else -> "${rep.issues.size} 条提示"
                    },
                    valueColor = when {
                        rep == null -> c.inkSecondary
                        rep.hasErrors -> c.error
                        rep.issues.isEmpty() -> c.inkBlue
                        else -> c.rose
                    },
                    expandedInitially = rep != null,
                    expandedContent = {
                        if (rep == null) {
                            Text("点击上方按钮检查双库关联与快照完整性", style = MaterialTheme.typography.bodySmall, color = c.inkTertiary)
                        } else {
                            Text(
                                rep.summaryCounts.entries.joinToString(" · ") { "${it.key} ${it.value}" },
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary,
                            )
                            rep.issues.forEach { issue ->
                                val col = when (issue.severity) {
                                    IntegritySeverity.ERROR -> c.error
                                    IntegritySeverity.WARNING -> c.rose
                                    IntegritySeverity.INFO -> c.inkSecondary
                                }
                                Text("${issue.code} · ${issue.message}", style = MaterialTheme.typography.bodySmall, color = col)
                            }
                        }
                    },
                )

                // 2. Full Backup & AES-256-GCM Encrypted Restore
                QuietSegmentedRow(
                    index = 1,
                    count = 5,
                    title = "全量备份与加密恢复",
                    value = if (backupPassphrase.isNotEmpty()) "AES-256-GCM" else "SHA-256",
                    valueColor = c.inkBlue,
                    expandedContent = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("包含药物资料目录", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                            Switch(
                                checked = includeCatalog,
                                onCheckedChange = { includeCatalog = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = c.onInkBlue,
                                    checkedTrackColor = c.inkBlue,
                                    uncheckedThumbColor = c.inkSecondary,
                                    uncheckedTrackColor = c.plateSubtle,
                                ),
                            )
                        }
                        QuietTextField(
                            value = backupPassphrase,
                            onValueChange = { backupPassphrase = it },
                            label = "备份加密 / 解密口令（留空则明文 SHA-256）",
                            isSecret = true,
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QuietPrimaryButton(
                                text = if (nativeFilePicker.isSupported) "保存备份文件" else "生成备份",
                                onClick = {
                                    scope.launch {
                                        val pass = backupPassphrase.takeIf { it.isNotEmpty() }
                                        val created = onCreateBackup(includeCatalog, pass)
                                        if (created != null) {
                                            val (sha, body, isEnc) = created
                                            payloadText = body
                                            val dateTag = RecordedTime.now().toLocalParts().formatDate()
                                            val suffix = if (isEnc) ".enc.json" else ".json"
                                            val saved = if (nativeFilePicker.isSupported) {
                                                nativeFilePicker.saveTextFile(
                                                    title = if (isEnc) "保存加密备份文件" else "保存 PsyLog 备份文件",
                                                    suggestedName = "psylog-backup-$dateTag$suffix",
                                                    content = body,
                                                    mimeType = "application/json",
                                                )
                                            } else {
                                                null
                                            }
                                            val modeTag = if (isEnc) "AES-256-GCM 加密" else "SHA-256"
                                            feedback = if (saved != null) {
                                                "已保存（$modeTag）到 $saved · ${sha.take(16)}…"
                                            } else {
                                                "$modeTag · ${sha.take(24)}…"
                                            }
                                        }
                                    }
                                },
                                enabled = enabled,
                            )
                            if (nativeFilePicker.isSupported) {
                                QuietTonalButton(
                                    text = "从文件读取",
                                    onClick = {
                                        scope.launch {
                                            val picked = nativeFilePicker.openTextFile(
                                                title = "选择 PsyLog 备份 JSON 文件",
                                                extensions = listOf("json"),
                                                mimeTypes = listOf("application/json", "text/plain", "*/*"),
                                            )
                                            if (picked != null) {
                                                payloadText = picked.content
                                                val v = onVerifyBackup(picked.content, backupPassphrase.takeIf { it.isNotEmpty() })
                                                feedback = "已读取 ${picked.fileName}" + (v?.message?.let { " · $it" } ?: "")
                                            }
                                        }
                                    },
                                    enabled = enabled,
                                )
                            }
                            QuietTonalButton(
                                text = "验签",
                                onClick = {
                                    val v = onVerifyBackup(payloadText, backupPassphrase.takeIf { it.isNotEmpty() })
                                    feedback = v?.message
                                },
                                enabled = enabled && payloadText.isNotBlank(),
                            )
                            QuietTonalButton(
                                text = "恢复",
                                onClick = {
                                    scope.launch {
                                        feedback = onRestoreBackup(payloadText, backupPassphrase.takeIf { it.isNotEmpty() })
                                    }
                                },
                                enabled = enabled && payloadText.isNotBlank(),
                            )
                        }
                        feedback?.let {
                            SelectionContainer {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = c.inkBlue)
                            }
                        }
                        QuietTextField(
                            value = payloadText,
                            onValueChange = { payloadText = it },
                            label = "备份 JSON / CSV 文本",
                            singleLine = false,
                            minLines = 8,
                        )
                    },
                )

                // 3. Dose CSV Export / Import
                QuietSegmentedRow(
                    index = 2,
                    count = 5,
                    title = "用药记录 CSV",
                    value = "导入 / 导出",
                    valueColor = c.inkSecondary,
                    expandedContent = {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QuietTonalButton(
                                text = if (nativeFilePicker.isSupported) "导出 CSV 文件" else "导出 CSV",
                                onClick = {
                                    scope.launch {
                                        val csv = onExportDoseCsv()
                                        payloadText = csv
                                        val count = (csv.lines().count { it.isNotBlank() } - 1).coerceAtLeast(0)
                                        val dateTag = RecordedTime.now().toLocalParts().formatDate()
                                        val saved = if (nativeFilePicker.isSupported) {
                                            nativeFilePicker.saveTextFile(
                                                title = "导出用药记录 CSV",
                                                suggestedName = "psylog-doses-$dateTag.csv",
                                                content = csv,
                                                mimeType = "text/csv",
                                            )
                                        } else {
                                            null
                                        }
                                        feedback = if (saved != null) {
                                            "已导出 $count 条到 $saved"
                                        } else {
                                            "已生成 CSV（$count 条）"
                                        }
                                    }
                                },
                                enabled = enabled,
                            )
                            if (nativeFilePicker.isSupported) {
                                QuietTonalButton(
                                    text = "读取 CSV 文件",
                                    onClick = {
                                        scope.launch {
                                            val picked = nativeFilePicker.openTextFile(
                                                title = "选择用药记录 CSV 文件",
                                                extensions = listOf("csv", "txt"),
                                                mimeTypes = listOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"),
                                            )
                                            if (picked != null) {
                                                payloadText = picked.content
                                                feedback = "已读取 ${picked.fileName}，点击导入 CSV 写入"
                                            }
                                        }
                                    },
                                    enabled = enabled,
                                )
                            }
                            QuietPrimaryButton(
                                text = "导入 CSV",
                                onClick = { scope.launch { feedback = onImportDoseCsv(payloadText) } },
                                enabled = enabled && payloadText.isNotBlank(),
                            )
                        }
                        feedback?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = c.inkBlue)
                        }
                        QuietTextField(
                            value = payloadText,
                            onValueChange = { payloadText = it },
                            label = "CSV 内容",
                            singleLine = false,
                            minLines = 6,
                        )
                    },
                )

                // 4. Local Field Encryption & App Lock
                QuietSegmentedRow(
                    index = 3,
                    count = 5,
                    title = "本地加密与应用锁",
                    value = if (isAppLockEnabled) "已加锁" else (if (masterKeyInfo?.osProtected == true) "系统密钥已保护" else "字段加密"),
                    valueColor = if (isAppLockEnabled) c.rose else c.inkBlue,
                    expandedContent = {
                        if (masterKeyInfo != null) {
                            Text(
                                text = "密钥托管：${masterKeyInfo.providerName} · 指纹 ${masterKeyInfo.keyFingerprintHex}",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkSecondary,
                            )
                            Text(
                                text = "受保护字段：用药备注 · 药效描述 · 检查结果 · 化验备注 · 报告正文与快照",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.inkTertiary,
                            )
                        }

                        if (isAppLockEnabled) {
                            QuietTextField(
                                value = currentPin,
                                onValueChange = { currentPin = it },
                                label = "当前应用锁口令",
                                isSecret = true,
                            )
                        }
                        QuietTextField(
                            value = newPin,
                            onValueChange = { newPin = it },
                            label = if (isAppLockEnabled) "新口令（留空表示不修改）" else "设置应用锁口令（至少 4 位）",
                            isSecret = true,
                        )
                        if (newPin.isNotEmpty()) {
                            QuietTextField(
                                value = confirmPin,
                                onValueChange = { confirmPin = it },
                                label = "确认口令",
                                isSecret = true,
                            )
                        }

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QuietPrimaryButton(
                                text = if (isAppLockEnabled) "更新口令" else "开启应用锁",
                                onClick = {
                                    if (newPin.length < 4) {
                                        lockFeedback = "口令至少需要 4 位字符"
                                        return@QuietPrimaryButton
                                    }
                                    if (newPin != confirmPin) {
                                        lockFeedback = "两次输入的口令不一致"
                                        return@QuietPrimaryButton
                                    }
                                    val err = onSetAppPasscode(if (isAppLockEnabled) currentPin else null, newPin)
                                    if (err == null) {
                                        currentPin = ""
                                        newPin = ""
                                        confirmPin = ""
                                        lockFeedback = "应用锁已保存（PBKDF2-HMAC-SHA256）"
                                    } else {
                                        lockFeedback = err
                                    }
                                },
                                enabled = newPin.isNotEmpty(),
                            )
                            if (isAppLockEnabled) {
                                QuietTonalButton(
                                    text = "立即锁定",
                                    onClick = onLockNow,
                                )
                                QuietTonalButton(
                                    text = "关闭应用锁",
                                    onClick = {
                                        val err = onDisableAppLock(currentPin)
                                        if (err == null) {
                                            currentPin = ""
                                            newPin = ""
                                            confirmPin = ""
                                            lockFeedback = "已关闭应用锁"
                                        } else {
                                            lockFeedback = err
                                        }
                                    },
                                    enabled = currentPin.isNotEmpty(),
                                )
                            }
                        }

                        lockFeedback?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = c.rose)
                        }
                    },
                )

                // 5. One-Click Clear Local Data (with two-step confirmation)
                QuietSegmentedRow(
                    index = 4,
                    count = 5,
                    title = "一键清除本地数据",
                    value = "清空",
                    valueColor = c.error,
                    expandedContent = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("同时清空药物资料目录", style = MaterialTheme.typography.bodySmall, color = c.inkSecondary)
                            Switch(
                                checked = clearIncludeCatalog,
                                onCheckedChange = {
                                    clearIncludeCatalog = it
                                    confirmingClear = false
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = c.onInkBlue,
                                    checkedTrackColor = c.inkBlue,
                                    uncheckedThumbColor = c.inkSecondary,
                                    uncheckedTrackColor = c.plateSubtle,
                                ),
                            )
                        }
                        if (!confirmingClear) {
                            QuietDeleteButton(
                                text = if (clearIncludeCatalog) "清空全部个人数据与药库" else "清空全部个人记录",
                                onClick = { confirmingClear = true },
                                enabled = enabled,
                            )
                        } else {
                            Text(
                                text = if (clearIncludeCatalog) {
                                    "确认永久清空所有个人记录与药物目录？建议先在上方保存备份，此操作不可撤销。"
                                } else {
                                    "确认永久清空所有个人药物、用药、计划、化验、药效、检查与报告？药物目录将保留。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = c.error,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuietDeleteButton(
                                    text = "确认清空",
                                    onClick = {
                                        scope.launch {
                                            onClearAllData(clearIncludeCatalog)
                                            confirmingClear = false
                                            integrityReport = null
                                            payloadText = ""
                                            feedback = null
                                        }
                                    },
                                    enabled = enabled,
                                )
                                QuietTonalButton(
                                    text = "取消",
                                    onClick = { confirmingClear = false },
                                )
                            }
                        }
                    },
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}
