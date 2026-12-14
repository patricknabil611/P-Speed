package com.example.core.export

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.local.SpeedTestResultEntity
import com.example.domain.model.SpeedUnit
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object HistoryExporter {

    private fun formatDate(timestampMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return sdf.format(Date(timestampMillis))
    }

    fun formatSingleAsText(
        context: Context,
        item: SpeedTestResultEntity,
        unit: SpeedUnit
    ): String {
        val unitLabel = if (unit == SpeedUnit.MBPS) {
            context.getString(R.string.unit_mbps)
        } else {
            context.getString(R.string.unit_mbs)
        }
        val locationStr = if (item.latitude != null && item.longitude != null) {
            String.format(Locale.US, "%.5f, %.5f", item.latitude, item.longitude)
        } else {
            context.getString(R.string.history_location_not_saved)
        }
        val signalStr = item.signalDbm?.let { "${it} dBm" } ?: context.getString(R.string.signal_unavailable)

        return buildString {
            appendLine("P Speed — ${formatDate(item.timestampMillis)}")
            appendLine("${context.getString(R.string.history_detail_network)}: ${item.networkType} (${item.operatorName.ifBlank { "-" }})")
            appendLine("${context.getString(R.string.metric_download)}: ${unit.formatValue(item.downloadMbps)} $unitLabel")
            appendLine("${context.getString(R.string.metric_upload)}: ${unit.formatValue(item.uploadMbps)} $unitLabel")
            appendLine("${context.getString(R.string.metric_ping)}: ${String.format(Locale.US, "%.1f", item.pingMs)} ms | ${context.getString(R.string.metric_jitter)}: ${String.format(Locale.US, "%.1f", item.jitterMs)} ms")
            appendLine("${context.getString(R.string.history_detail_signal)}: $signalStr")
            appendLine("${context.getString(R.string.history_detail_server)}: ${item.serverProvider}")
            append("${context.getString(R.string.history_detail_location)}: $locationStr")
        }
    }

    fun formatListAsText(
        context: Context,
        items: List<SpeedTestResultEntity>,
        unit: SpeedUnit
    ): String {
        return items.joinToString("\n\n---\n\n") { formatSingleAsText(context, it, unit) }
    }

    fun buildCsvContent(items: List<SpeedTestResultEntity>): String {
        val header = "date_time,network_type,operator,signal_dbm,download_mbps,upload_mbps,ping_ms,jitter_ms,server,latitude,longitude"
        val rows = items.map { item ->
            listOf(
                csvEscape(formatDate(item.timestampMillis)),
                csvEscape(item.networkType),
                csvEscape(item.operatorName),
                item.signalDbm?.toString() ?: "",
                String.format(Locale.US, "%.2f", item.downloadMbps),
                String.format(Locale.US, "%.2f", item.uploadMbps),
                String.format(Locale.US, "%.2f", item.pingMs),
                String.format(Locale.US, "%.2f", item.jitterMs),
                csvEscape(item.serverProvider),
                item.latitude?.let { String.format(Locale.US, "%.6f", it) } ?: "",
                item.longitude?.let { String.format(Locale.US, "%.6f", it) } ?: ""
            ).joinToString(",")
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    fun shareText(context: Context, text: String, chooserTitle: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "P Speed")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    fun shareCsv(context: Context, items: List<SpeedTestResultEntity>, chooserTitle: String) {
        runCatching {
            val csv = buildCsvContent(items)
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportDir, "pspeed_history_${System.currentTimeMillis()}.csv")
            file.writeText(csv, Charsets.UTF_8)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "P Speed History CSV")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    private fun csvEscape(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
