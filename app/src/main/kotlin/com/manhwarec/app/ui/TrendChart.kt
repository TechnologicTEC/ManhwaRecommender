package com.manhwarec.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.manhwarec.catalog.SeriesTrend
import com.manhwarec.history.Day
import com.manhwarec.rec.Recommender
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val startDayKey = ExtraStore.Key<Int>()
private val labelEveryKey = ExtraStore.Key<Int>()
private val dateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())

/** Only the range the numbers move in, with a little room above and below (not from zero, which would flatten it). */
private object PaddedRange : CartesianLayerRangeProvider {
    private fun pad(minY: Double, maxY: Double) = ((maxY - minY) * 0.1).takeIf { it > 0 } ?: (abs(maxY) * 0.05).coerceAtLeast(1.0)
    override fun getMinY(minY: Double, maxY: Double, extraStore: ExtraStore) = minY - pad(minY, maxY)
    override fun getMaxY(minY: Double, maxY: Double, extraStore: ExtraStore) = maxY + pad(minY, maxY)
}

/**
 * One number over the last 90 days. Only days with a real reading are drawn: the line goes straight
 * across a missing day rather than inventing a value for it.
 */
@Composable
fun TrendChart(trend: SeriesTrend, modifier: Modifier = Modifier) {
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(trend) {
        val start = trend.points.first().day
        val span = trend.points.last().day - start
        producer.runTransaction {
            lineModel { series(x = trend.points.map { it.day - start }, y = trend.points.map { it.value }) }
            extras {
                it[startDayKey] = start
                it[labelEveryKey] = (span / 3).coerceAtLeast(1)
            }
        }
    }
    val dates = remember {
        CartesianValueFormatter { context, x, _ ->
            val start = context.model.extraStore[startDayKey]
            LocalDate.parse(Day.iso(start + x.roundToLong().toInt())).format(dateFormat)
        }
    }
    val numbers = remember { CartesianValueFormatter { _, y, _ -> Recommender.compact(y.roundToLong().toInt()) } }
    ProvideVicoTheme(rememberM3VicoTheme()) {
        CartesianChartHost(
            chart = rememberCartesianChart(
                rememberLineCartesianLayer(rangeProvider = PaddedRange),
                startAxis = VerticalAxis.rememberStart(valueFormatter = numbers),
                bottomAxis = HorizontalAxis.rememberBottom(
                    valueFormatter = dates,
                    itemPlacer = remember { HorizontalAxis.ItemPlacer.aligned(spacing = { it[labelEveryKey] }) },
                ),
            ),
            modelProducer = producer,
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
            modifier = modifier.fillMaxWidth().height(200.dp),
        )
    }
}
