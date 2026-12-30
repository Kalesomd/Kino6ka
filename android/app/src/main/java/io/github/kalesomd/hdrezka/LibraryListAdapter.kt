package io.github.kalesomd.hdrezka

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

enum class LibraryScreen { NONE, FAVORITES, HISTORY, CACHE }

data class LibraryReturnState(
    val screen: LibraryScreen,
    val filter: FavoriteFilterType = FavoriteFilterType.ALL,
    val categoryId: Long? = null,
    val scrollPos: Int = 0,
    val scrollTop: Int = 0,
    val focusKey: String? = null,
    val fromColdStart: Boolean = false,
)

data class LibraryRowData(
    val key: String,
    val title: String,
    val meta: String,
    val posterUrl: String?,
    val primaryLabel: String?,
    val primaryEnabled: Boolean = true,
    val progressVisible: Boolean = false,
    val progressBarVisible: Boolean = false,
    val progressText: String = "",
    val progressPercent: Int = 0,
)

/**
 * Адаптер списков избранного/истории: переиспользует ViewHolder-элементы,
 * лениво загружает обложки вне главного потока и отменяет устаревшие загрузки.
 */
class LibraryListAdapter(
    private val context: Context,
    private val posterCache: PosterCache,
    private val posterExecutor: ExecutorService,
    private val onOpen: (Int) -> Unit,
    private val onPrimary: (Int) -> Unit,
    private val onActions: (Int) -> Unit,
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val items = ArrayList<LibraryRowData>()
    private val activeFutures = HashSet<Future<*>>()
    @Volatile
    private var generation = 0L

    fun submit(newItems: List<LibraryRowData>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun append(more: List<LibraryRowData>) {
        if (more.isEmpty()) return
        items.addAll(more)
        notifyDataSetChanged()
    }

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }

    fun itemAt(position: Int): LibraryRowData? = items.getOrNull(position)

    fun cancelPosters() {
        generation++
        for (future in activeFutures) future.cancel(true)
        activeFutures.clear()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): Any = items[position]
    override fun getItemId(position: Int): Long = position.toLong() and 0xffffffffL

    override fun hasStableIds(): Boolean = false

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view: View
        val holder: Holder
        if (convertView == null) {
            view = inflater.inflate(R.layout.item_library, parent, false)
            holder = Holder(
                main = view.findViewById(R.id.library_item_main),
                poster = view.findViewById(R.id.library_item_poster),
                title = view.findViewById(R.id.library_item_title),
                meta = view.findViewById(R.id.library_item_meta),
                progressText = view.findViewById(R.id.library_item_progress_text),
                progress = view.findViewById(R.id.library_item_progress),
                primary = view.findViewById(R.id.library_item_primary),
                actions = view.findViewById(R.id.library_item_actions),
            )
            view.tag = holder
        } else {
            view = convertView
            holder = view.tag as Holder
        }
        val item = items[position]
        holder.title.text = item.title
        holder.meta.text = item.meta
        holder.primary.text = item.primaryLabel ?: ""
        holder.primary.isEnabled = item.primaryEnabled
        holder.primary.visibility = if (item.primaryLabel.isNullOrBlank()) View.GONE else View.VISIBLE
        holder.primary.setOnClickListener { onPrimary(position) }
        holder.actions.setOnClickListener { onActions(position) }
        holder.main.setOnClickListener { onOpen(position) }
        if (item.progressVisible) {
            holder.progressText.visibility = View.VISIBLE
            holder.progressText.text = item.progressText
        } else {
            holder.progressText.visibility = View.GONE
        }
        if (item.progressBarVisible) {
            holder.progress.visibility = View.VISIBLE
            holder.progress.progress = item.progressPercent.coerceIn(0, 100)
        } else {
            holder.progress.visibility = View.GONE
        }
        bindPoster(holder, item)
        return view
    }

    private fun bindPoster(holder: Holder, item: LibraryRowData) {
        val url = item.posterUrl
        holder.posterFuture?.cancel(true)
        holder.posterFuture = null
        holder.poster.setTag(R.id.library_item_poster, url)
        holder.poster.setImageResource(R.drawable.ic_poster_placeholder)
        if (url.isNullOrBlank()) return
        val myGeneration = generation
        val newFuture = posterExecutor.submit {
            val bitmap = runCatching { posterCache.load(url) }.getOrNull()
            mainHandler.post {
                if (myGeneration != generation) return@post
                if (holder.poster.getTag(R.id.library_item_poster) != url) return@post
                if (bitmap != null) holder.poster.setImageBitmap(bitmap)
                else holder.poster.setImageResource(R.drawable.ic_poster_placeholder)
            }
        }
        holder.posterFuture = newFuture
        activeFutures.add(newFuture)
        if (activeFutures.size > 64) {
            activeFutures.removeAll { it.isDone }
        }
    }

    private class Holder(
        val main: View,
        val poster: ImageView,
        val title: TextView,
        val meta: TextView,
        val progressText: TextView,
        val progress: ProgressBar,
        val primary: Button,
        val actions: Button,
    ) {
        var posterFuture: Future<*>? = null
    }
}
