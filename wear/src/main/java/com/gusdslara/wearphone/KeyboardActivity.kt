package com.gusdslara.wearphone

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import com.gusdslara.wearphone.core.TextBuf

/**
 * Campo de texto nativo com o conteúdo atual, para o teclado do relógio corrigir em vez de só acrescentar. Fica numa
 * tela própria, só com o campo: dentro do Compose, a troca de foco deixava o teclado preso a uma conexão morta e o
 * que se digitava se perdia. O texto segue para o celular conforme o teclado o entrega; em campo protegido, só ao
 * confirmar. Se o foco do celular mudar de campo, fecha sem aplicar nada (ver TypingSession).
 */
class KeyboardActivity : Activity(), Keyboard {
    private val handler = Handler(Looper.getMainLooper())
    private val close = Runnable { done() }
    private val reopen = Runnable {
        fresh?.let { if (field.text.toString() != it.text) put(it) }
        fresh = null
        ime.showSoftInput(field, 0)
    }
    private val ime get() = getSystemService(InputMethodManager::class.java)
    private lateinit var field: EditText
    private var secure = false
    private var closing = false
    /** Texto posto por nós, não digitado. */
    private var showing = false
    /** Texto a mostrar quando o teclado reabrir. */
    private var fresh: TextBuf? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = model ?: return finish()
        secure = t.ui.mode == TextMode.SECURE
        t.beginTyping(this)
        val side = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)

        field = EditText(this).apply {
            setTextColor(Tok.text.toArgb())
            setHintTextColor(Tok.muted.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Tok.input.fontSize.value)
            gravity = Gravity.TOP or Gravity.START
            background = rounded(Tok.surface.toArgb(), Tok.radiusSm)
            px(Tok.gap).let { setPadding(it, it, it, it) }
            inputType = InputType.TYPE_CLASS_TEXT or when {
                secure -> InputType.TYPE_TEXT_VARIATION_PASSWORD
                t.ui.multiline -> InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                else -> InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            typeface = Typeface.DEFAULT
            imeOptions = EditorInfo.IME_ACTION_DONE or if (secure) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
            isSaveEnabled = false
            hint = if (secure) "Digite a senha" else t.ui.hint.ifBlank { "Escreva aqui" }
            if (!secure) {
                setText(t.ui.buf.text)
                setSelection(t.ui.buf.start.coerceAtMost(text.length), t.ui.buf.end.coerceAtMost(text.length))
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (showing || fresh != null) return
                    if (!secure) model?.type(TextBuf.of(s?.toString().orEmpty(), selectionStart, selectionEnd))
                    if (closing) finishIn(150)
                }
            })
            // O teclado pode entregar o último trecho só depois de avisar que terminou: fechar na hora o perderia.
            setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) finishIn(500); false }
        }
        val ok = TextView(this).apply {
            text = "Pronto"
            contentDescription = "Pronto"
            setTextColor(Tok.onAccent.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Tok.body.fontSize.value)
            gravity = Gravity.CENTER
            background = rounded(Tok.accent.toArgb(), Tok.radius)
            setPadding(px(Tok.gapLg), 0, px(Tok.gapLg), 0)
            minHeight = px(Tok.target)
            setOnClickListener { done() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (side * 0.14f).toInt(), 0, 0)
            addView(field, LinearLayout.LayoutParams((side * 0.8f).toInt(), (side * 0.4f).toInt()))
            addView(ok, LinearLayout.LayoutParams(WRAP_CONTENT, px(Tok.target)).apply { topMargin = px(Tok.gapSm) })
        })
        field.requestFocus()
    }

    /** Pedir o teclado antes de a janela ter foco é ignorado em parte dos relógios. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !closing && ::field.isInitialized) field.post {
            ime.showSoftInput(field, 0)
        }
    }

    private fun px(d: Dp) = (d.value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Dp) = GradientDrawable().apply { setColor(color); cornerRadius = px(radius).toFloat() }

    private fun finishIn(ms: Long) {
        closing = true
        handler.removeCallbacks(close)
        handler.postDelayed(close, ms)
    }

    /**
     * O teclado do relógio guarda a palavra em composição e a devolveria inteira na tecla seguinte: reabri-lo é o que
     * o faz ler o campo de novo. O que chegar enquanto ele fecha é essa sobra, e não vai para o celular.
     */
    override fun show(buf: TextBuf) {
        put(buf)
        if (closing) return
        fresh = buf
        ime.hideSoftInputFromWindow(field.windowToken, 0)
        handler.removeCallbacks(reopen)
        handler.postDelayed(reopen, 300)
    }

    private fun put(buf: TextBuf) {
        showing = true
        field.setText(buf.text)
        field.setSelection(buf.start, buf.end)
        showing = false
    }

    override fun leave() {
        ime.hideSoftInputFromWindow(field.windowToken, 0)
        finish()
    }

    private fun done() {
        val s = field.text.toString()
        if (secure && s.isNotEmpty()) model?.submit(s)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        // Só na saída: o teclado ainda pode entregar um trecho entre o fechar e aqui.
        if (::field.isInitialized) model?.endTyping(this)
        super.onDestroy()
    }

    companion object {
        /** Mesmo processo, mesma vida da MainActivity. Sem ele (processo recriado), a tela se fecha. */
        var model: TextModel? = null
    }
}
