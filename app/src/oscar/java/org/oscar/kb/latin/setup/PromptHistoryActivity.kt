// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin.setup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import helium314.keyboard.latin.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** What the user dictated, and the texts the online extra replaced, newest first. */
object PromptHistory {
    fun add(context: Context, text: String) {
        val now = System.currentTimeMillis()
        thread { AppDatabase.getDatabase(context).promptDao().insert(Prompt(text, now)) }
    }
}

/** Shows [PromptHistory]. The menu calls it "Developer logs". */
class PromptHistoryActivity : OscarActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showScreen(R.layout.oscar_history)
        val adapter = Adapter()
        findViewById<RecyclerView>(R.id.recycler_view).also {
            it.layoutManager = LinearLayoutManager(this)
            it.adapter = adapter
        }
        AppDatabase.getDatabase(this).promptDao().allPrompts.observe(this) { adapter.show(it) }
    }

    private class Adapter : RecyclerView.Adapter<Adapter.Holder>() {
        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val time: TextView = view.findViewById(R.id.timestampTextView)
            val text: TextView = view.findViewById(R.id.tvAIOutput)
        }

        private var prompts = emptyList<Prompt>()
        private val format = SimpleDateFormat("MMM dd, yy hh:mm a", Locale.US)

        fun show(newPrompts: List<Prompt>) {
            prompts = newPrompts
            notifyDataSetChanged()
        }

        override fun getItemCount() = prompts.size.coerceAtLeast(1) // one line says that there is nothing

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.oscar_history_item, parent, false))

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val context = holder.itemView.context
            val prompt = prompts.getOrNull(position)
            holder.time.text = prompt?.let { context.getString(R.string.oscar_history_entry, format.format(Date(it.timestamp))) }
            holder.text.text = prompt?.userInput ?: context.getString(R.string.oscar_history_empty)
            holder.text.setOnLongClickListener {
                if (prompt != null) copy(context, prompt.userInput)
                prompt != null
            }
        }

        private fun copy(context: Context, text: String) {
            (context.getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Oscar", text))
            Toast.makeText(context, R.string.toast_msg_clipboard_copy, Toast.LENGTH_SHORT).show()
        }
    }
}
