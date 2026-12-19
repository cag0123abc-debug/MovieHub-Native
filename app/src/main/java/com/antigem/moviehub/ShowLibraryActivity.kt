package com.antigem.moviehub

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class ShowLibraryActivity : AppCompatActivity() {
    private lateinit var db: MovieDb
    private lateinit var adapter: TvShowAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_show_library)
        db = MovieDb(this)
        val rv = findViewById<RecyclerView>(R.id.showsRv)
        adapter = TvShowAdapter { show ->
            startActivity(Intent(this, ShowDetailActivity::class.java).putExtra("showId", show.id))
        }
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
        findViewById<Button>(R.id.addShowBtn).setOnClickListener { createShow() }
        refresh()
    }

    override fun onResume() { super.onResume(); if (::db.isInitialized) refresh() }

    private fun createShow() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 12, 40, 4)
        }
        val title = EditText(this).apply { hint = "Show title" }
        val year = EditText(this).apply { hint = "Year (optional)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        box.addView(title); box.addView(year)
        AlertDialog.Builder(this).setTitle("Add TV show").setView(box)
            .setPositiveButton("Create") { _, _ ->
                val name = title.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Enter a show title", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val id = db.createShow(name, year.text.toString())
                if (id > 0) {
                    refresh()
                    startActivity(Intent(this, ShowDetailActivity::class.java).putExtra("showId", id))
                } else Toast.makeText(this, "Could not create show", Toast.LENGTH_LONG).show()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun refresh() {
        val shows = db.shows()
        adapter.submit(shows, shows.associate { it.id to db.episodesInShow(it.id).size })
        findViewById<View>(R.id.showsEmpty).visibility = if (shows.isEmpty()) View.VISIBLE else View.GONE
    }
}

private class TvShowAdapter(
    private val onClick: (TvShow) -> Unit
) : RecyclerView.Adapter<TvShowAdapter.Holder>() {
    private var items: List<TvShow> = emptyList()
    private var counts: Map<Long, Int> = emptyMap()

    class Holder(val root: LinearLayout, val title: TextView, val meta: TextView) :
        RecyclerView.ViewHolder(root)

    fun submit(shows: List<TvShow>, episodeCounts: Map<Long, Int>) {
        items = shows
        counts = episodeCounts
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val root = LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(22, 18, 22, 18)
            background = parent.context.getDrawable(R.drawable.bg_card)
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 12
            }
        }
        val title = TextView(parent.context).apply {
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(parent.context.getColor(R.color.textPrimary))
        }
        val meta = TextView(parent.context).apply {
            textSize = 12f
            setTextColor(parent.context.getColor(R.color.textSecondary))
        }
        root.addView(title); root.addView(meta)
        return Holder(root, title, meta)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val show = items[position]
        val count = counts[show.id] ?: 0
        holder.title.text = "📺  " + show.title
        holder.meta.text = listOf(show.year, "$count episode(s)").filter { it.isNotBlank() }.joinToString(" · ")
        holder.root.setOnClickListener { onClick(show) }
    }
}