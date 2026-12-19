package com.antigem.moviehub

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class MovieAdapter(
    private val layoutRes: Int,
    private var items: List<Movie>,
    private val onClick: (Movie) -> Unit,
    private val onLongClick: (Movie) -> Unit = {}
) : RecyclerView.Adapter<MovieAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val poster: ImageView = v.findViewById(R.id.poster)
        val title: TextView = v.findViewById(R.id.title)
        val sub: TextView = v.findViewById(R.id.sub)
        val progress: ProgressBar = v.findViewById(R.id.progress)
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(layoutRes, parent, false))
    override fun getItemCount() = items.size
    fun submit(newItems: List<Movie>) { items = newItems; notifyDataSetChanged() }
    override fun onBindViewHolder(h: VH, pos: Int) {
        val m = items[pos]
        val bmp = loadBitmapScaled(m.posterPath)
        if (bmp != null) h.poster.setImageBitmap(bmp) else h.poster.setImageResource(android.R.drawable.ic_menu_gallery)
        h.title.text = (if (m.watchlist == 1) "☆ " else "") + m.title
        h.sub.text = listOf(m.year, m.genre).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { MovieStorage.humanSize(m.sizeBytes) }
        val pct = if (m.durationMs > 0) ((m.posMs * 100) / m.durationMs).toInt().coerceIn(0, 100) else 0
        h.progress.progress = pct
        h.progress.visibility = if (pct in 1..99) View.VISIBLE else View.INVISIBLE
        h.itemView.setOnClickListener { onClick(m) }
        h.itemView.setOnLongClickListener { onLongClick(m); true }
    }
}

class GenreChipAdapter(
    private var items: List<String>,
    private var selected: String,
    private val onSelect: (String) -> Unit
) : RecyclerView.Adapter<GenreChipAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val chip: TextView = v as TextView
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val tv = TextView(parent.context).apply {
            layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding(36, 14, 36, 16)
            textSize = 13f
        }
        (tv.layoutParams as ViewGroup.MarginLayoutParams).marginEnd = 16
        return VH(tv)
    }
    override fun getItemCount() = items.size
    fun submit(newItems: List<String>, newSelected: String) {
        items = newItems; selected = newSelected; notifyDataSetChanged()
    }
    override fun onBindViewHolder(h: VH, pos: Int) {
        val g = items[pos]
        val isSel = g == selected
        h.chip.text = if (g.isEmpty()) "All" else g
        h.chip.setTextColor(if (isSel) android.graphics.Color.WHITE else 0xFF9AA3B8.toInt())
        h.chip.setTypeface(null, if (isSel) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        h.chip.background = h.itemView.resources.getDrawable(
            if (isSel) R.drawable.bg_chip_selected else R.drawable.bg_chip_unselected, null)
        h.chip.setOnClickListener { onSelect(g) }
    }
}
