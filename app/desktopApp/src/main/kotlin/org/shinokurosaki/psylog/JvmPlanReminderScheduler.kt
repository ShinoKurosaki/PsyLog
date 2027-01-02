package org.shinokurosaki.psylog

import java.awt.Image
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

class JvmPlanReminderScheduler(
    private val onReminderFired: (ScheduledReminderItem) -> Unit = {},
) : PlanReminderScheduler {

    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "psylog-plan-reminders").apply { isDaemon = true }
    }
    private val futures = mutableListOf<ScheduledFuture<*>>()
    private var trayIcon: TrayIcon? = null

    override val platformHint: String = "桌面运行期间系统托盘提醒"

    @Synchronized
    override fun syncReminders(items: List<ScheduledReminderItem>) {
        cancelAll()
        val now = System.currentTimeMillis()
        val maxAheadMs = 7L * 24L * 3_600_000L
        items
            .filter { it.triggerAtEpochMillis in (now + 1_000L)..(now + maxAheadMs) }
            .sortedBy { it.triggerAtEpochMillis }
            .take(32)
            .forEach { item ->
                val delayMs = (item.triggerAtEpochMillis - now).coerceAtLeast(1_000L)
                val future = executor.schedule(
                    {
                        dispatchDesktopNotification(item)
                        onReminderFired(item)
                    },
                    delayMs,
                    TimeUnit.MILLISECONDS,
                )
                futures += future
            }
    }

    @Synchronized
    override fun cancelAll() {
        futures.forEach { it.cancel(false) }
        futures.clear()
    }

    fun shutdown() {
        cancelAll()
        executor.shutdownNow()
        trayIcon?.let { icon ->
            try {
                if (SystemTray.isSupported()) {
                    SystemTray.getSystemTray().remove(icon)
                }
            } catch (_: Throwable) {
                // Ignore tray cleanup failure on shutdown
            }
        }
        trayIcon = null
    }

    private fun dispatchDesktopNotification(item: ScheduledReminderItem) {
        try {
            if (!SystemTray.isSupported()) return
            val icon = getOrCreateTrayIcon() ?: return
            val subtitle = listOfNotNull(
                item.doseLabel.takeIf { it.isNotBlank() },
                item.routeLabel.takeIf { it.isNotBlank() },
                item.scheduledTimeLabel.takeIf { it.isNotBlank() }?.let { "计划 $it" },
            ).joinToString(" · ")
            icon.displayMessage(
                "PsyLog 用药提醒 · ${item.medicationName}",
                subtitle.ifBlank { "已到计划用药时间" },
                TrayIcon.MessageType.INFO,
            )
        } catch (_: Throwable) {
            // Gracefully ignore if OS tray notifications are unavailable
        }
    }

    @Synchronized
    private fun getOrCreateTrayIcon(): TrayIcon? {
        trayIcon?.let { return it }
        if (!SystemTray.isSupported()) return null
        val image: Image = Thread.currentThread().contextClassLoader
            ?.getResourceAsStream("icon.png")
            ?.use { ImageIO.read(it) }
            ?: BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        val created = TrayIcon(image, "PsyLog").apply {
            isImageAutoSize = true
        }
        SystemTray.getSystemTray().add(created)
        trayIcon = created
        return created
    }
}
