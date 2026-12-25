package com.therafsh.dboard.translate

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.method.TextKeyListener
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputConnection
import com.therafsh.dboard.Lang
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Live translation. While it is on, the keyboard types into [source], a text of its own shown above the keys, and the
 * translation of that text stands in the app's field as composing text, renewed as the typing goes on. [finish] makes it
 * final and starts the next text.
 */
class Translator(view: View, target: Lang, private val app: () -> InputConnection?, private val listener: Listener) {

    interface Listener {
        /** the text, its translation or [problem] has changed: draw it again */
        fun onTranslatorChanged()
        /** the text was taken over and [source] is empty again */
        fun onTranslatorCleared()
    }

    enum class Problem { OFFLINE, QUOTA, FAILED, TOO_LONG }

    private data class Job(val text: String, val to: Lang)

    /** what the keyboard edits instead of the app's field */
    val source = Source(view)
    var target = target
        private set
    val from: Lang get() = other(target)
    var problem: Problem? = null
        private set

    private val engine = MyMemory()

    /** the translation as it stands in the app's field (composing) */
    private var output = ""
    private var lead = ""
    private var done: Job? = null
    private var finishing = false
    private var busy = false
    private var busySince = 0L
    /** since when (uptime) a translation of the text is on its way, or 0 */
    val waitingSince: Long get() = if (busy && source.text.isNotBlank()) busySince else 0L
    private var again = false
    private var closed = false
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val ask = Runnable { request() }

    private fun job() = Job(source.text.trim().toString(), target)

    /** the other way round; a text already translated is finished, for it is in the wrong language now */
    fun swap() {
        if (output.isNotEmpty()) take()
        target = other(target)
        done = null
        changed()
    }

    private fun changed() {
        if (closed) return
        finishing = false
        main.removeCallbacks(ask)
        if (source.text.isBlank()) {
            show("")
            problem = null
            done = null
        } else {
            main.postDelayed(ask, PAUSE_MS)   // only at a pause in the typing: every request uses up free characters
        }
        listener.onTranslatorChanged()
    }

    private fun request() {
        main.removeCallbacks(ask)
        val job = job()
        if (closed || job.text.isEmpty() || job == done) return
        if (job.text.length > MAX_CHARS) { fail(Problem.TOO_LONG); return }
        if (busy) { again = true; return }   // one at a time: answers cannot overtake each other
        busy = true
        busySince = SystemClock.uptimeMillis()
        again = false
        listener.onTranslatorChanged()
        worker.execute {
            var text = ""
            var problem: Problem? = null
            try {
                text = engine.translate(job.text, job.to).trim()
            } catch (e: Exception) {
                Log.w("dboard", "translation failed", e)
                problem = when (e) { is IOException -> Problem.OFFLINE; is MyMemory.Quota -> Problem.QUOTA; else -> Problem.FAILED }
            }
            main.post { answered(job, text, problem) }
        }
    }

    private fun answered(job: Job, text: String, failure: Problem?) {
        busy = false
        if (closed) return
        val current = job()
        if (failure != null) {
            if (current.text.isNotEmpty()) fail(failure)
        } else if (current.text.isNotEmpty() && job.to == current.to && continues(job.text, current.text)) {
            problem = null
            done = job
            show(text)
            if (finishing && job == current) { take(); return }
        }
        listener.onTranslatorChanged()
        if (again) request()
    }

    /** the text has been edited since, but is still the same one (not the next text after [finish]) */
    private fun continues(asked: String, now: String) = now.startsWith(asked) || asked.startsWith(now) || output.isNotEmpty()

    private fun fail(p: Problem) {
        problem = p
        finishing = false
        listener.onTranslatorChanged()
    }

    private fun show(text: String) {
        val ic = app() ?: return
        if (text.isEmpty() && output.isEmpty()) return
        if (output.isEmpty()) {
            val prev = ic.getTextBeforeCursor(1, 0)?.lastOrNull()
            lead = if (prev == null || prev.isWhitespace() || prev in "([{«\"'\u200C") "" else " "
        }
        output = if (text.isEmpty()) "" else lead + text
        ic.setComposingText(output, 1)
    }

    /**
     * Return: the translation becomes ordinary text of the app – at once, or when the answer for the last words is there.
     * False if there is nothing to finish (the key is then the app's).
     */
    fun finish(): Boolean {
        if (source.text.isBlank()) return false
        if (job() == done) take()
        else { finishing = true; request() }
        return true
    }

    private fun take() {
        app()?.finishComposingText()
        next()
    }

    /** an empty text again; what stands in the app stays */
    private fun next() {
        output = ""
        finishing = false
        source.text.clear()
        listener.onTranslatorCleared()
    }

    /** The app reports its cursor: moved by the user, or the text gone (a send button) – then this text is over. */
    fun onAppSelection(start: Int, end: Int, composingStart: Int, composingEnd: Int) {
        if (output.isEmpty()) return
        val moved = composingStart >= 0 && (start != composingEnd || end != composingEnd)
        val lost = composingStart < 0 && app()?.getTextBeforeCursor(output.length, 0)?.toString()?.let { it != output } == true
        if (moved || lost) take()
    }

    /** [keepText]: with no translation at all (offline, say), the text itself is put into the app rather than lost */
    fun close(keepText: Boolean) {
        if (closed) return
        val ic = app()
        if (keepText && output.isEmpty() && source.text.isNotBlank()) ic?.commitText(source.text.toString(), 1)
        else if (output.isNotEmpty()) ic?.finishComposingText()
        closed = true
        main.removeCallbacks(ask)
        worker.shutdownNow()
    }

    inner class Source(private val view: View) : BaseInputConnection(view, true) {
        /** every change of the text goes through this one method */
        val text: Editable = object : SpannableStringBuilder() {
            override fun replace(start: Int, end: Int, tb: CharSequence, tbstart: Int, tbend: Int): SpannableStringBuilder {
                super.replace(start, end, tb, tbstart, tbend)
                changed()
                return this
            }
        }.also { Selection.setSelection(it, 0) }

        val cursor: Int get() = Selection.getSelectionEnd(text).coerceIn(0, text.length)

        override fun getEditable(): Editable = text

        override fun setSelection(start: Int, end: Int): Boolean = super.setSelection(start, end).also { listener.onTranslatorChanged() }

        /** the keyboard's own delete and cursor keys; with no text here every key is the app's */
        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (text.isEmpty()) return app()?.sendKeyEvent(event) ?: false
            if (event.action != KeyEvent.ACTION_DOWN) return true
            when (event.keyCode) {
                KeyEvent.KEYCODE_DEL -> TextKeyListener.getInstance().backspace(view, text, event.keyCode, event)
                KeyEvent.KEYCODE_DPAD_LEFT -> step(if (from.rtl) 1 else -1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> step(if (from.rtl) -1 else 1)
            }
            return true
        }

        private fun step(by: Int) {
            val at = cursor
            if (at + by !in 0..text.length) return
            val to = Character.offsetByCodePoints(text, at, by)
            setSelection(to, to)
        }

        override fun performEditorAction(actionCode: Int): Boolean = app()?.performEditorAction(actionCode) ?: false
    }

    companion object {
        private const val PAUSE_MS = 700L
        private const val MAX_CHARS = 2000
        private fun other(l: Lang) = if (l == Lang.FA) Lang.EN else Lang.FA
    }
}
