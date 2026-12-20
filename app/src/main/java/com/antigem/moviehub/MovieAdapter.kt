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
    private val onLongClick: (Movie) -> Unit = {},
    private val onSelectionChanged: (Int) -> Unit = {}
) : RecyclerView.Adapter<MovieAdapter.VH>() {

    var selectionMode = false
        private set
    val selectedIds = mutableSetOf<Long>()

    fun setSelectionMode(on: Boolean) {
        selectionMode = on
        if (!on) selectedIds.clear()
        notifyDataSetChanged()
        onSelectionChanged(selectedIds.size)
    }
    fun clearSelection() { selectedIds.clear(); notifyDataSetChanged(); onSelectionChanged(0) }
    private fun toggleSelect(m: Movie, pos: Int) {
        if (!selectedIds.add(m.id)) selectedIds.remove(m.id)
        notifyItemChanged(pos)
        onSelectionChanged(selectedIds.size)
    }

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
        val prefix = when {
            selectionMode && selectedIds.contains(m.id) -> "✓ "
            m.favorite == 1 -> "★ "
            m.watchlist == 1 -> "☆ "
            else -> ""
        }
        h.title.text = prefix + m.title
        val metaParts = mutableListOf<String>()
        if (m.showId > 0 && m.seasonNumber > 0 && m.episodeNumber > 0) metaParts.add("S%02dE%02d".format(m.seasonNumber, m.episodeNumber))
        if (m.year.isNotBlank()) metaParts.add(m.year)
        if (m.genre.isNotBlank()) metaParts.add(m.genre)
        if (m.userRating > 0) metaParts.add("★ ${m.userRating}")
        h.sub.text = metaParts.joinToString(" · ").ifEmpty { MovieStorage.humanSize(m.sizeBytes) }
        h.itemView.setBackgroundColor(
            if (selectionMode && selectedIds.contains(m.id)) 0x338B5CF6 else android.graphics.Color.TRANSPARENT)
        // Subtle native press feedback for poster and continue-watching cards.
        h.itemView.animate().cancel()
        h.itemView.scaleX = 1f
        h.itemView.scaleY = 1f
        h.itemView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    view.animate().scaleX(0.975f).scaleY(0.975f).setDuration(90).start()
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
                }
            }
            false
        }
        val pct = if (m.durationMs > 0) ((m.posMs * 100) / m.durationMs).toInt().coerceIn(0, 100) else 0
        h.progress.progress = pct
        h.progress.visibility = if (pct in 1..99) View.VISIBLE else View.INVISIBLE
        h.itemView.setOnClickListener { if (selectionMode) toggleSelect(m, pos) else onClick(m) }
        h.itemView.setOnLongClickListener {
            if (selectionMode) { toggleSelect(m, pos); true } else { onLongClick(m); true }
        }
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

class FolderAdapter(
    private var items: List<Folder>,
    private var counts: Map<Long, Int> = emptyMap(),
    private val onClick: (Folder) -> Unit
) : RecyclerView.Adapter<FolderAdapter.VH>() {
    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: TextView = v.findViewById(R.id.folderIcon)
        val name: TextView = v.findViewById(R.id.folderName)
        val sub: TextView = v.findViewById(R.id.folderSub)
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_folder, parent, false))
    override fun getItemCount() = items.size
    fun submit(newItems: List<Folder>, newCounts: Map<Long, Int>) {
        items = newItems; counts = newCounts; notifyDataSetChanged()
    }
    override fun onBindViewHolder(h: VH, pos: Int) {
        val f = items[pos]
        val isShort = f.type == "short"
        h.icon.text = if (isShort) "⚡" else "🎬"
        h.name.text = f.name
        val n = counts[f.id] ?: 0
        h.sub.text = (if (isShort) "Shorts" else "Movies") + " · " + n + if (n == 1) " item" else " items"
        h.itemView.setOnClickListener { onClick(f) }
    }
}
