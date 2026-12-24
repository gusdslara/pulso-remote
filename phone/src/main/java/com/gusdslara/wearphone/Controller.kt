package com.gusdslara.wearphone

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.gusdslara.wearphone.core.Act
import com.gusdslara.wearphone.core.AppEntry
import com.gusdslara.wearphone.core.FieldEditor
import com.gusdslara.wearphone.core.Gesture
import com.gusdslara.wearphone.core.PinEntry
import com.gusdslara.wearphone.core.PinResult
import java.util.concurrent.Executors

/** Executa no celular o que o relógio pede: toques, gestos, ações, PIN e texto. */
class Controller(private val svc: WearPhoneService) {
    private val worker = Executors.newSingleThreadExecutor()
    private val pm = svc.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val km = svc.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    private val audio = svc.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var awakeLock: PowerManager.WakeLock? = null

    // ---------- gestos ----------

    fun gesture(g: Gesture) {
        if (g.xs.isEmpty()) return
        worker.execute {
            // Tela apagada: um esbarrão no relógio não pode acender o celular. Para isso existe Acordar.
            if (!pm.isInteractive) return@execute
            val (w, h) = svc.screenSize()
            val path = Path()
            fun px(v: Float, size: Int) = (v.coerceIn(0f, 1f) * (size - 1))
            path.moveTo(px(g.xs[0], w), px(g.ys[0], h))
            for (i in 1 until g.xs.size) path.lineTo(px(g.xs[i], w), px(g.ys[i], h))
            val dur = g.ts.last().toLong().coerceIn(1, GestureDescription.getMaxGestureDuration())
            val stroke = GestureDescription.StrokeDescription(path, 0, dur)
            svc.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
            holdAwake()
        }
    }

    private fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return svc.dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 40)).build(),
            null, null,
        )
    }

    private fun swipeUp() {
        val (w, h) = svc.screenSize()
        val path = Path().apply { moveTo(w / 2f, h * 0.85f); lineTo(w / 2f, h * 0.35f) }
        svc.dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 220)).build(),
            null, null,
        )
    }

    // ---------- ações ----------

    fun action(a: Int) = worker.execute {
        when (a) {
            Act.BACK -> global(AccessibilityService.GLOBAL_ACTION_BACK)
            Act.HOME -> global(AccessibilityService.GLOBAL_ACTION_HOME)
            Act.RECENTS -> global(AccessibilityService.GLOBAL_ACTION_RECENTS)
            Act.NOTIFICATIONS -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            Act.QUICK_SETTINGS -> global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            Act.POWER_DIALOG -> global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            Act.SCREENSHOT -> global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            Act.LOCK -> {
                releaseAwake()
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                Thread.sleep(400)
                svc.broadcastInfo()
            }
            Act.WAKE -> { wakeScreen(); svc.broadcastInfo() }
            Act.SHOW_BOUNCER -> { wakeScreen(); Thread.sleep(300); showBouncer() }
            Act.VOL_UP -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            Act.VOL_DOWN -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            Act.ENTER -> svc.fields.enter()
            Act.DELETE -> svc.fields.legacy(FieldEditor::legacyDelete)
            Act.FLUID_ON -> svc.startActivity(
                Intent(svc, ProjectionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ).also { svc.broadcastToast("Toque em \"Iniciar\" no celular") }
            Act.FLUID_OFF -> svc.stopService(Intent(svc, ProjectionService::class.java))
        }
    }

    private fun global(id: Int) {
        if (!pm.isInteractive) { wakeScreen(); Thread.sleep(350) }
        svc.performGlobalAction(id)
        svc.capturer.boost()
        holdAwake()
    }

    // ---------- tela ligada ----------

    @Suppress("DEPRECATION")
    fun wakeScreen() {
        if (!pm.isInteractive) {
            // Com targetSdk 33 o ACQUIRE_CAUSES_WAKEUP liga a tela direto.
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "wearphone:wake",
            )
            wl.acquire(3000)
            Thread.sleep(250)
            if (!pm.isInteractive) startWake(dismiss = false)
        }
        holdAwake()
    }

    /** Mantém a tela do celular acesa enquanto o relógio está assistindo (opção). */
    @Suppress("DEPRECATION")
    @Synchronized
    fun holdAwake() {
        if (!svc.prefs.keepAwake || svc.sessions.isEmpty() || !pm.isInteractive) return
        val lock = awakeLock ?: pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "wearphone:watching")
            .also { it.setReferenceCounted(false); awakeLock = it }
        lock.acquire(10 * 60 * 1000L)
    }

    @Synchronized
    fun releaseAwake() {
        awakeLock?.let { if (it.isHeld) it.release() }
    }

    private fun startWake(dismiss: Boolean) {
        runCatching {
            svc.startActivity(
                Intent(svc, WakeActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(WakeActivity.EXTRA_DISMISS, dismiss),
            )
        }.onFailure { Log.w(TAG, "WakeActivity falhou", it) }
    }

    private fun showBouncer() {
        if (!km.isKeyguardLocked) return
        startWake(dismiss = true)
    }

    // ---------- PIN / senha ----------

    fun unlock(pin: String, submit: Boolean) = worker.execute {
        try {
            wakeScreen()
            Thread.sleep(300)
            if (!km.isKeyguardLocked) return@execute svc.broadcastToast("Celular já desbloqueado")
            if (findKey('1') == null && findPasswordField() == null) {
                showBouncer()
                if (!waitFor(2500) { findKey('1') != null || findPasswordField() != null }) {
                    swipeUp()
                    waitFor(1800) { findKey('1') != null || findPasswordField() != null }
                }
            }
            val field = if (findKey('1') == null) findPasswordField() else null
            val result = if (field != null) {
                if (!setText(field, pin)) PinResult.MISSING_KEY
                else if (!submit) PinResult.TYPED
                else if (field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) PinResult.SUBMITTED
                else PinResult.NO_ENTER
            } else {
                PinEntry(
                    key = ::findKey,
                    click = { k -> click(k).also { Thread.sleep(90) } },
                    erase = { findBackspace()?.let { click(it) }; Thread.sleep(60) },
                    enter = { Thread.sleep(150); findEnter()?.let { click(it) } ?: false },
                ).type(km.isKeyguardLocked, pin, submit)
            }
            when (result) {
                PinResult.MISSING_KEY -> svc.broadcastToast("Não consegui digitar o PIN. Nada foi confirmado; use a tela.")
                PinResult.SUBMITTED, PinResult.NO_ENTER -> {
                    // Alguns teclados confirmam sozinhos no último dígito, por isso NO_ENTER também espera.
                    if (waitFor(3000) { !km.isKeyguardLocked }) Unit
                    else svc.broadcastToast(if (result == PinResult.SUBMITTED) "PIN não aceito" else "Confirme o PIN na tela")
                }
                PinResult.ALREADY_UNLOCKED, PinResult.TYPED -> Unit
            }
            svc.broadcastInfo()
            svc.fields.onChanged()
            svc.capturer.boost()
            holdAwake()
        } catch (t: Throwable) {
            Log.w(TAG, "unlock falhou: ${t.javaClass.simpleName}")
            svc.broadcastToast("Não consegui desbloquear")
        }
    }

    private fun waitFor(ms: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (cond()) return true
            Thread.sleep(150)
        }
        return cond()
    }

    private fun roots(): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>()
        runCatching { svc.windows.mapNotNullTo(list) { it.root } }
        runCatching { svc.rootInActiveWindow?.let { list.add(it) } }
        return list
    }

    private fun findById(id: String): AccessibilityNodeInfo? {
        for (r in roots()) {
            r.findAccessibilityNodeInfosByViewId(id)?.firstOrNull { it.isVisibleToUser }?.let { return it }
        }
        return null
    }

    private fun scan(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        for (r in roots()) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(r)
            var guard = 0
            while (queue.isNotEmpty() && guard++ < 3000) {
                val n = queue.removeFirst()
                if (n.isVisibleToUser && match(n)) return n
                for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun AccessibilityNodeInfo.label(): String =
        (text?.toString() ?: contentDescription?.toString() ?: "").trim()

    private fun findKey(d: Char): AccessibilityNodeInfo? {
        findById("com.android.systemui:id/key$d")?.let { return it }
        val s = d.toString()
        return scan { n ->
            val pkg = n.packageName?.toString() ?: ""
            if (!pkg.contains("systemui")) return@scan false
            val t = n.text?.toString()?.trim()
            val c = n.contentDescription?.toString()?.trim()
            t == s || c == s || (c != null && (c.startsWith("$s,") || c.startsWith("$s ")))
        }
    }

    private fun findEnter(): AccessibilityNodeInfo? {
        findById("com.android.systemui:id/key_enter")?.let { return it }
        val words = setOf("ok", "enter", "entrar", "confirmar", "concluído", "concluido", "done", "desbloquear")
        return scan { n ->
            (n.packageName?.toString() ?: "").contains("systemui") && n.label().lowercase() in words
        }
    }

    private fun findBackspace(): AccessibilityNodeInfo? {
        findById("com.android.systemui:id/delete_button")?.let { return it }
        val words = setOf("apagar", "excluir", "backspace", "delete", "suprimir")
        return scan { n ->
            (n.packageName?.toString() ?: "").contains("systemui") && n.label().lowercase() in words
        }
    }

    private fun findPasswordField(): AccessibilityNodeInfo? {
        findById("com.android.systemui:id/passwordEntry")?.let { if (it.isEditable) return it }
        return scan { n ->
            (n.packageName?.toString() ?: "").contains("systemui") && n.isEditable && n.isPassword
        }
    }

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var node: AccessibilityNodeInfo? = n
        while (node != null && !node.isClickable) node = node.parent
        if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
        // Fallback: toque físico no centro do botão.
        val r = Rect(); n.getBoundsInScreen(r)
        if (r.isEmpty) return false
        return tapAt(r.exactCenterX(), r.exactCenterY())
    }

    // ---------- texto ----------

    private fun setText(n: AccessibilityNodeInfo, value: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** TEXT da 2.0.1. */
    fun typeText(s: String) = svc.fields.legacy { FieldEditor.legacyInsert(it, s) }

    // ---------- apps ----------

    fun listApps(): List<AppEntry> {
        val pm = svc.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = HashSet<String>()
        return pm.queryIntentActivities(intent, 0)
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == svc.packageName || !seen.add(pkg)) return@mapNotNull null
                val label = runCatching { ri.loadLabel(pm).toString().trim() }.getOrDefault(pkg).ifEmpty { pkg }
                AppEntry(pkg, label)
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    fun launchApp(pkg: String) = worker.execute {
        try {
            if (!pm.isInteractive) {
                wakeScreen()
                Thread.sleep(350)
            }
            val intent = svc.packageManager.getLaunchIntentForPackage(pkg)
            if (intent == null) {
                svc.broadcastToast("Não foi possível abrir o app")
                return@execute
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            svc.startActivity(intent)
            holdAwake()
        } catch (t: Throwable) {
            Log.w(TAG, "launchApp falhou para $pkg", t)
            svc.broadcastToast("Não foi possível abrir o app")
        }
    }

    fun release() {
        releaseAwake()
        worker.shutdownNow()
    }

    companion object { private const val TAG = "WearPhoneControl" }
}
