package com.kdt

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.matheustgp.brasillauncher.R
import com.matheustgp.brasillauncher.databinding.ViewLoggerBinding
import com.matheustgp.brasillauncher.logview.LogAdapter
import com.matheustgp.brasillauncher.logview.LogFilter
import com.matheustgp.brasillauncher.logview.LogHub
import com.matheustgp.brasillauncher.logview.LogLevel
import com.matheustgp.brasillauncher.logview.LogLine
import com.matheustgp.brasillauncher.setting.AllSettings
import com.matheustgp.brasillauncher.utils.anim.ViewAnimUtils
import com.matheustgp.brasillauncher.utils.path.PathManager
import com.movtery.anim.AnimCallback
import com.movtery.anim.animations.Animations
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tela de log do jogo.
 *
 * Desempenho: o log chega por uma thread nativa, vai para um [com.matheustgp.brasillauncher.logview.LogStore] limitado
 * (5000 linhas, linhas longas cortadas) e a tela só é atualizada a cada [FLUSH_MS] ms com o lote que chegou, numa lista
 * que desenha só as linhas visíveis. A versão antiga acrescentava cada linha a um único TextView (relayout do log
 * inteiro por linha, memória sem limite, uma tarefa na thread de interface por linha) e fazia fdatasync por linha no JNI.
 *
 * Recursos: filtro por gravidade (com contagem), busca com destaque, pausar, copiar (tudo ou uma linha com toque longo),
 * limpar, ir ao último erro, tamanho da letra, histórico anterior à abertura (lido do latestlog.txt) e rolagem
 * automática inteligente (some quando você rola para cima; o botão "novas" leva de volta ao fim).
 */
class LoggerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ConstraintLayout(context, attrs) {
    private val binding: ViewLoggerBinding = ViewLoggerBinding.inflate(LayoutInflater.from(context), this, true)
    private val store = LogHub.store
    private val handler = Handler(Looper.getMainLooper())
    private val adapter = LogAdapter { line -> copyText(line.text, 1) }
    private val layoutManager = LinearLayoutManager(context)

    private var isShowing = false
    private var outputOn = false
    private var paused = false
    private var following = true
    private var unseen = 0
    private var shownEndId = 0L
    private var minLevel = LogLevel.DEBUG
    private var query = ""

    private val flushPending = AtomicBoolean(false)
    private val flushRunnable = Runnable {
        flushPending.set(false)
        if (!paused) flushNow() else updateHeader()
    }
    private val searchRunnable = Runnable {
        query = binding.logSearch.text.toString().trim()
        adapter.query = query
        rebuild()
    }

    init {
        binding.logList.apply {
            layoutManager = this@LoggerView.layoutManager
            adapter = this@LoggerView.adapter
            itemAnimator = null // sem animação: com dezenas de linhas por segundo só gastaria CPU
            setHasFixedSize(false)
            setItemViewCacheSize(20)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    following = !rv.canScrollVertically(1)
                    if (following) unseen = 0
                    updatePill()
                }
            })
        }
        adapter.textSizeSp = sizeSp

        binding.toggleLog.setOnCheckedChangeListener { _, isChecked -> if (isChecked) startOutput() else stopOutput() }
        binding.toggleLog.isChecked = false
        binding.cancel.setOnClickListener { setVisibilityWithAnim(false) }

        binding.logBtnPause.setOnClickListener { setPaused(!paused) }
        binding.logBtnCopy.setOnClickListener { copyVisible() }
        binding.logBtnClear.setOnClickListener {
            store.clear()
            unseen = 0
            adapter.replaceAll(emptyList())
            shownEndId = store.endId
            updateHeader()
        }
        binding.logBtnLastError.setOnClickListener { jumpToLastError() }
        binding.logBtnSizeDown.setOnClickListener { changeSize(-1f) }
        binding.logBtnSizeUp.setOnClickListener { changeSize(1f) }
        binding.logNewPill.setOnClickListener {
            if (paused) setPaused(false)
            scrollToEnd()
        }

        val chips = listOf(
            binding.logChipAll to LogLevel.DEBUG,
            binding.logChipInfo to LogLevel.INFO,
            binding.logChipWarn to LogLevel.WARN,
            binding.logChipError to LogLevel.ERROR
        )
        chips.forEach { (chip, level) -> chip.setOnClickListener { selectLevel(level) } }
        selectLevel(LogLevel.DEBUG, rebuild = false)

        binding.logSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                handler.removeCallbacks(searchRunnable)
                handler.postDelayed(searchRunnable, SEARCH_DEBOUNCE_MS) // digitar não refaz a lista a cada letra
            }
        })
        binding.logSearch.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard(v)
                true
            } else false
        }
        updateHeader()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        binding.toggleLog.isChecked = visibility == VISIBLE
        if (visibility != VISIBLE) hideKeyboard(binding.logSearch)
    }

    override fun onDetachedFromWindow() {
        LogHub.unsubscribe(this)
        handler.removeCallbacksAndMessages(null)
        flushPending.set(false) // senão, ao voltar à tela, nenhuma atualização seria agendada de novo
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (outputOn) subscribe()
    }

    fun toggleViewWithAnim() = setVisibilityWithAnim(!isShowing)

    fun setVisibilityWithAnim(visibility: Boolean) {
        if (isShowing == visibility) return
        isShowing = visibility

        ViewAnimUtils.setViewAnim(
            this,
            if (visibility) Animations.BounceInUp else Animations.SlideOutDown,
            (AllSettings.animationSpeed.getValue() * 0.7).toLong(),
            AnimCallback { setVisibility(VISIBLE) },
            AnimCallback { setVisibility(if (visibility) VISIBLE else GONE) }
        )
    }

    /** Mostra o log e, se o botão de fechar for tocado, avisa [listener] (usado quando o jogo caiu e o log é a explicação). */
    fun forceShow(listener: OnCloseClickListener) {
        setVisibilityWithAnim(true)
        binding.cancel.setOnClickListener { listener.onClick() }
    }

    fun interface OnCloseClickListener {
        fun onClick()
    }

    // ---------------------------------------------------------------- saída ligada/desligada

    private fun startOutput() {
        if (outputOn) return
        outputOn = true
        // O arquivo é a fonte completa: relê o final dele e depois acompanha ao vivo (sem lacuna nem linha repetida)
        store.clear()
        LogHub.loadTail(PathManager.FILE_LATEST_LOG)
        subscribe()
        following = true
        rebuild()
    }

    private fun stopOutput() {
        if (!outputOn) return
        outputOn = false
        LogHub.unsubscribe(this) // o JNI volta a pular a chamada cara por linha; o que já está na tela continua
        updateHeader()
    }

    private fun subscribe() {
        LogHub.subscribe(this) { text ->
            store.append(text)
            // Uma atualização de tela no máximo a cada FLUSH_MS, não importa quantas linhas cheguem
            if (flushPending.compareAndSet(false, true)) handler.postDelayed(flushRunnable, FLUSH_MS)
        }
    }

    // ---------------------------------------------------------------- lista

    private fun matches(line: LogLine) = LogFilter.matches(line, minLevel, query)

    /** Refaz a lista inteira com o filtro e a busca atuais (troca de filtro, busca, limpar, primeira carga). */
    private fun rebuild() {
        val all = store.snapshot()
        shownEndId = store.endId
        adapter.replaceAll(if (minLevel == LogLevel.DEBUG && query.isEmpty()) all else all.filter(::matches))
        unseen = 0
        if (following) scrollToEndNow()
        updateHeader()
    }

    private fun flushNow() {
        val fresh = store.linesFrom(shownEndId)
        shownEndId = store.endId
        if (fresh.isNotEmpty()) {
            val shown = if (minLevel == LogLevel.DEBUG && query.isEmpty()) fresh else fresh.filter(::matches)
            adapter.append(shown, store.startId)
            if (following) scrollToEndNow() else unseen += shown.size
        }
        updateHeader()
    }

    private fun scrollToEndNow() {
        val last = adapter.itemCount - 1
        if (last >= 0) binding.logList.scrollToPosition(last)
    }

    private fun scrollToEnd() {
        following = true
        unseen = 0
        scrollToEndNow()
        updatePill()
    }

    private fun jumpToLastError() {
        val index = adapter.lastIndexOfLevel(LogLevel.ERROR)
        if (index < 0) {
            Toast.makeText(context, R.string.bl_log_no_error, Toast.LENGTH_SHORT).show()
            return
        }
        following = false
        layoutManager.scrollToPositionWithOffset(index, 80)
        updatePill()
    }

    // ---------------------------------------------------------------- controles

    private fun setPaused(value: Boolean) {
        paused = value
        binding.logBtnPause.text = context.getString(if (paused) R.string.bl_log_resume else R.string.bl_log_pause)
        binding.logBtnPause.isSelected = paused
        if (!paused) flushNow() else updateHeader()
    }

    private fun selectLevel(level: LogLevel, rebuild: Boolean = true) {
        minLevel = level
        binding.logChipAll.isSelected = level == LogLevel.DEBUG
        binding.logChipInfo.isSelected = level == LogLevel.INFO
        binding.logChipWarn.isSelected = level == LogLevel.WARN
        binding.logChipError.isSelected = level == LogLevel.ERROR
        listOf(binding.logChipAll, binding.logChipInfo, binding.logChipWarn, binding.logChipError).forEach {
            it.setTextColor(if (it.isSelected) Color.parseColor("#0B0B10") else Color.parseColor("#E8E6F2"))
        }
        if (rebuild) rebuild()
    }

    private fun changeSize(delta: Float) {
        sizeSp = (sizeSp + delta).coerceIn(MIN_SIZE_SP, MAX_SIZE_SP)
        adapter.textSizeSp = sizeSp
    }

    private fun copyVisible() {
        val count = adapter.itemCount
        val from = maxOf(0, count - COPY_MAX_LINES)
        val text = buildString {
            for (i in from until count) append(adapter.item(i).text).append('\n')
        }
        copyText(text, count - from)
    }

    private fun copyText(text: String, lines: Int) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        // O limite do sistema para a área de transferência é cerca de 1 MB: corta o começo se passar
        val safe = if (text.length > COPY_MAX_CHARS) text.substring(text.length - COPY_MAX_CHARS) else text
        clipboard.setPrimaryClip(ClipData.newPlainText("log", safe))
        Toast.makeText(context, context.getString(R.string.bl_log_copied, lines.toString()), Toast.LENGTH_SHORT).show()
    }

    private fun hideKeyboard(view: View) {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(view.windowToken, 0)
        binding.logSearch.clearFocus()
    }

    // ---------------------------------------------------------------- cabeçalho

    private fun updateHeader() {
        val total = store.size
        val warn = store.count(LogLevel.WARN)
        val err = store.count(LogLevel.ERROR) + store.count(LogLevel.FATAL)
        // Só mexe no texto quando ele mudou: setText pede novo layout, e isto roda a cada atualização do log
        setIfChanged(binding.logCount, context.getString(R.string.bl_log_lines, total.toString()) +
            if (paused) " · " + context.getString(R.string.bl_log_paused) else "")
        setIfChanged(binding.logChipWarn, chipText(R.string.bl_log_warn, warn + err))
        setIfChanged(binding.logChipError, chipText(R.string.bl_log_error, err))
        binding.logStatusIndicator.backgroundTintList = android.content.res.ColorStateList.valueOf(
            Color.parseColor(if (!outputOn) "#6C697C" else if (paused) "#F2C14E" else "#26EB26")
        )
        binding.logEmpty.visibility = if (adapter.itemCount == 0) VISIBLE else GONE
        updatePill()
    }

    private fun setIfChanged(view: android.widget.TextView, text: String) {
        if (view.text.toString() != text) view.text = text
    }

    private fun chipText(label: Int, count: Int): String =
        context.getString(label) + if (count > 0) " $count" else ""

    private fun updatePill() {
        val pending = if (paused) (store.endId - shownEndId).toInt() else 0
        val n = unseen + pending
        val show = n > 0 && (!following || paused)
        binding.logNewPill.visibility = if (show) VISIBLE else GONE
        if (show) binding.logNewPill.text = context.getString(R.string.bl_log_new_lines, n.toString())
    }

    companion object {
        private const val FLUSH_MS = 120L
        private const val SEARCH_DEBOUNCE_MS = 250L
        private const val COPY_MAX_LINES = 3000
        private const val COPY_MAX_CHARS = 500_000
        private const val MIN_SIZE_SP = 8f
        private const val MAX_SIZE_SP = 20f

        /** Tamanho da letra, lembrado entre uma abertura e outra da tela (até o processo acabar). */
        private var sizeSp = 11f
    }
}
