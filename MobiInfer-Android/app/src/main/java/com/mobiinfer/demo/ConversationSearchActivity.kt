package com.mobiinfer.demo

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ConversationSearchActivity : AppCompatActivity() {
    private var searchJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_conversation_search)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        val input = findViewById<EditText>(R.id.et_search_conversations)
        val list = findViewById<ListView>(R.id.list_search_conversations)
        var results: List<ConversationMeta> = emptyList()
        val labels = mutableListOf<String>()
        val adapter = ArrayAdapter(this, R.layout.item_conversation_search, R.id.tv_search_result, labels)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val meta = results.getOrNull(position) ?: return@setOnItemClickListener
            setResult(
                RESULT_OK,
                Intent().putExtra(EXTRA_CONVERSATION_ID, meta.id),
            )
            finish()
        }
        fun render(items: List<ConversationMeta>) {
            results = items
            labels.clear()
            labels.addAll(items.map {
                ConversationStore.displayTitle(it, getString(R.string.default_conversation_title))
            })
            adapter.notifyDataSetChanged()
        }
        fun search(query: String) {
            searchJob?.cancel()
            searchJob = lifecycleScope.launch {
                if (query.isNotBlank()) delay(160)
                val items = withContext(ConversationStore.ioDispatcher) {
                    ConversationStore.search(applicationContext, query)
                }
                if (isDestroyed || isFinishing) return@launch
                render(items)
            }
        }
        input.doAfterTextChanged { search(it?.toString().orEmpty()) }
        search("")
    }

    companion object {
        const val EXTRA_CONVERSATION_ID = "conversation_id"
    }
}
