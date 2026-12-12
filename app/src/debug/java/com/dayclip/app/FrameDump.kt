package com.dayclip.app

import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import java.io.File

/** Только для отладочной сборки: настройка эффектов и кадры последнего экспорта. */
class FrameDump : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        intent.getStringExtra("fire")?.let { Reminders.fire(context, it); return }
        intent.getStringExtra("set")?.let { pairs ->
            val edit = context.getSharedPreferences("dayclip", Context.MODE_PRIVATE).edit()
            pairs.split(",").forEach { pair ->
                val (key, value) = pair.split("=")
                if (value == "true" || value == "false") edit.putBoolean(key, value == "true") else edit.putString(key, value)
            }
            edit.commit()
            return
        }
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val id = context.contentResolver.query(
            collection, arrayOf(MediaStore.Video.Media._ID),
            "${MediaStore.Video.Media.RELATIVE_PATH} = ?", arrayOf(ClipRepository.EXPORT_PATH),
            "${MediaStore.Video.Media._ID} DESC",
        )?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return
        val r = MediaMetadataRetriever()
        r.setDataSource(context, ContentUris.withAppendedId(collection, id))
        val times = intent.getStringExtra("times")?.split(",")?.map { it.toLong() } ?: listOf(1_000_000L, 4_500_000L)
        times.forEachIndexed { i, t ->
            val frame = r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST) ?: return@forEachIndexed
            File(context.getExternalFilesDir(null), "frame$i.png").outputStream().use {
                frame.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        r.release()
    }
}
