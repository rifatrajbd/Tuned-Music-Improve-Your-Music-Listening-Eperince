package com.tunedplus.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.widget.RemoteViews
import androidx.media3.common.Player
import com.tunedplus.music.MainActivity
import com.tunedplus.music.R

/**
 * Home screen widget: cover, title, artist and previous / play-pause / next. Colors follow the
 * wallpaper on Android 12+. The playback service pushes updates; buttons talk to the player in
 * this process directly, and when nothing is playing every tap just opens the app.
 */
class TunedWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = push(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val p = player ?: return
        when (intent.action) {
            ACTION_PLAY_PAUSE -> if (p.isPlaying) p.pause() else { if (p.playbackState == Player.STATE_IDLE) p.prepare(); p.play() }
            ACTION_NEXT -> if (p.hasNextMediaItem()) p.seekToNextMediaItem()
            ACTION_PREVIOUS -> p.seekToPrevious()
        }
    }

    /** What the widget shows. */
    data class State(
        val title: String? = null,
        val artist: String? = null,
        val art: Bitmap? = null,
        val isPlaying: Boolean = false,
    )

    companion object {
        private const val ACTION_PLAY_PAUSE = "com.tunedplus.music.widget.PLAY_PAUSE"
        private const val ACTION_NEXT = "com.tunedplus.music.widget.NEXT"
        private const val ACTION_PREVIOUS = "com.tunedplus.music.widget.PREVIOUS"

        /** The playback service's player while it runs; null when the service is gone. */
        @Volatile var player: Player? = null
        @Volatile private var state = State()

        /** Called by the playback service whenever the song or play state changes. */
        fun update(context: Context, newState: State) {
            state = newState
            push(context)
        }

        /** Back to the idle "Tap to start listening" look (the service stopped). */
        fun reset(context: Context) {
            player = null
            state = State()
            push(context)
        }

        private fun push(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, TunedWidget::class.java))
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, views(context))
        }

        private fun views(context: Context): RemoteViews {
            val s = state
            val active = player != null && s.title != null
            val v = RemoteViews(context.packageName, R.layout.widget_player)
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.widget_root, open)
            v.setOnClickPendingIntent(R.id.widget_art, open)
            v.setOnClickPendingIntent(R.id.widget_text, open)

            if (active) {
                v.setTextViewText(R.id.widget_title, s.title)
                v.setTextViewText(R.id.widget_artist, s.artist.orEmpty())
                if (s.art != null) v.setImageViewBitmap(R.id.widget_art, s.art)
                else v.setImageViewResource(R.id.widget_art, R.drawable.ic_w_music)
                v.setImageViewResource(R.id.widget_play, if (s.isPlaying) R.drawable.ic_w_pause else R.drawable.ic_w_play)
                v.setOnClickPendingIntent(R.id.widget_play, broadcast(context, ACTION_PLAY_PAUSE, 1))
                v.setOnClickPendingIntent(R.id.widget_next, broadcast(context, ACTION_NEXT, 2))
                v.setOnClickPendingIntent(R.id.widget_prev, broadcast(context, ACTION_PREVIOUS, 3))
                v.setViewVisibility(R.id.widget_prev, View.VISIBLE)
                v.setViewVisibility(R.id.widget_next, View.VISIBLE)
            } else {
                v.setTextViewText(R.id.widget_title, context.getString(R.string.widget_idle_title))
                v.setTextViewText(R.id.widget_artist, context.getString(R.string.widget_idle_subtitle))
                v.setImageViewResource(R.id.widget_art, R.drawable.ic_w_music)
                v.setImageViewResource(R.id.widget_play, R.drawable.ic_w_play)
                v.setOnClickPendingIntent(R.id.widget_play, open)
                v.setViewVisibility(R.id.widget_prev, View.GONE)
                v.setViewVisibility(R.id.widget_next, View.GONE)
            }
            return v
        }

        private fun broadcast(context: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, code,
                Intent(context, TunedWidget::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        /** Square, rounded cover small enough for a widget update (they have a size limit). */
        fun roundedCover(source: Bitmap, sizePx: Int = 192, radiusPx: Float = 40f): Bitmap {
            val side = minOf(source.width, source.height)
            val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
            val scaled = Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
            val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            Canvas(out).drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), radiusPx, radiusPx, paint)
            return out
        }
    }
}
